import assert from 'node:assert/strict'
import test from 'node:test'
import { createHeritageAdminState } from './heritageAdminState.js'
import { modules, routes, envelope, record, sourceDto, serviceFixture, deferred, flush, admin } from './heritageAdminTestSupport.js'

async function ready(module = 'events', status = 'DRAFT') {
  const fixture = serviceFixture(); fixture.status(status)
  const store = createHeritageAdminState(fixture.service); store.start(); store.selectModule(module)
  await store.selectVillage('42').done
  assert.equal(store.selectRecord('3'), true)
  await store.review().done; await flush()
  assert.equal(store.getSnapshot().reviewStatus, 'ready')
  return { ...fixture, store }
}
for (const module of modules) {
  test(`${module}: successful review is required, confirmation is explicit, duplicate verification submits one POST`, async () => {
    const fixture = await ready(module), { store } = fixture
    assert.equal(store.submit('verify'), null)
    store.confirm(true)
    const first = store.submit('verify'), second = store.submit('verify')
    assert.ok(first); assert.equal(second, null); assert.equal(store.getSnapshot().mutationStatus, 'pending')
    await first.done; await flush()
    assert.equal(store.getSnapshot().record.verificationStatus, 'VERIFIED')
    assert.equal(store.getSnapshot().success, 'verify')
    assert.equal(store.getSnapshot().review, null)
    assert.equal(store.getSnapshot().confirmed, false)
    assert.equal(store.submit('verify'), null)
    assert.equal(fixture.calls.filter(call => call.init.method === 'POST').length, 1)
    assert.equal(fixture.calls.at(-1).path, `/${routes[modules.indexOf(module)]}`)
  })
  for (const status of ['VERIFIED', 'UNDER_REVIEW', 'REJECTED', 'DISPUTED']) {
    test(`${module}: ${status} reopens to DRAFT with a required reason, then requires a fresh review`, async () => {
      const fixture = await ready(module, status), { store } = fixture
      store.confirm(true); assert.equal(store.submit('reopen'), null)
      assert.equal(fixture.calls.some(call => call.init.method === 'POST'), false)
      store.setReason('إصلاح المحتوى والمراجع'); assert.equal(store.getSnapshot().confirmed, false)
      store.confirm(true)
      await store.submit('reopen').done; await flush()
      assert.equal(store.getSnapshot().record.verificationStatus, 'DRAFT')
      assert.equal(store.getSnapshot().reason, '')
      assert.equal(store.getSnapshot().reviewStatus, 'required')
      assert.equal(store.submit('verify'), null)
      assert.deepEqual(fixture.calls.find(call => call.init.method === 'POST').init.body,
        { reviewToken: envelope(module).reviewToken, reason: 'إصلاح المحتوى والمراجع' })
    })
  }
}
for (const error of [Object.assign(new Error('private'), { status: 400 }), Object.assign(new Error('private'), { status: 404 }), Object.assign(new Error('private'), { status: 409 }),
  Object.assign(new Error('private'), { kind: 'network' }), Object.assign(new Error('private'), { status: 503 }), new TypeError('Malformed successful response')]) {
  test(`mutation failure ${error.status ?? error.kind ?? error.name} invalidates review without automatic retry`, async () => {
    const fixture = await ready(), { store } = fixture
    fixture.handle(() => { throw error })
    store.confirm(true); await store.submit('verify').done
    assert.equal(store.getSnapshot().reviewStatus, 'required')
    assert.equal(store.getSnapshot().review, null)
    assert.equal(store.getSnapshot().mutationError, error)
    if (error.status === 404) { assert.equal(store.getSnapshot().records, null); assert.equal(store.getSnapshot().listStatus, 'error') }
    store.confirm(true); assert.equal(store.getSnapshot().confirmed, false)
    assert.equal(store.submit('verify'), null)
    assert.equal(fixture.calls.filter(call => call.init.method === 'POST').length, 1)
    fixture.handle(() => envelope('events'))
    await store.review().done; await flush()
    assert.equal(store.getSnapshot().confirmed, false)
    assert.equal(store.submit('verify'), null) // Refresh alone never confirms or POSTs unseen content.
  })
}
test('a confirmed mutation survives failed list refresh and GET-only retry, without another POST', async () => {
  const fixture = await ready(), { store } = fixture
  fixture.handle(path => {
    if (path.endsWith('/verify')) return envelope('events', 'VERIFIED')
    throw Object.assign(new Error('Refresh failed'), { status: 503 })
  })
  store.confirm(true); await store.submit('verify').done; await flush()
  assert.equal(store.getSnapshot().success, 'verify')
  assert.equal(store.getSnapshot().record.verificationStatus, 'VERIFIED')
  assert.equal(store.getSnapshot().listStatus, 'error')
  await store.reloadList().done
  assert.equal(store.getSnapshot().success, 'verify')
  assert.equal(store.getSnapshot().record.verificationStatus, 'VERIFIED')
  assert.equal(fixture.calls.filter(call => call.init.method === 'POST').length, 1)
})
test('after 409 only an explicit refreshed review and new confirmation can submit the newly displayed token', async () => {
  const fixture = await ready(), { store } = fixture
  fixture.handle(() => { throw Object.assign(new Error('Conflict'), { status: 409 }) })
  store.confirm(true); await store.submit('verify').done
  const count = fixture.calls.length
  const updated = { ...record('events'), description: 'محتوى تغيّر ويحتاج فحصًا جديدًا' }
  fixture.handle((path, options) => {
    if (path === '/sources') return [sourceDto]
    if (path.endsWith('/review')) return { record: updated, reviewToken: 'b'.repeat(64) }
    if (path.endsWith('/verify')) {
      assert.deepEqual(options.body, { reviewToken: 'b'.repeat(64) })
      return { record: { ...updated, verificationStatus: 'VERIFIED' }, reviewToken: 'c'.repeat(64) }
    }
    return { content: [{ ...updated, verificationStatus: 'VERIFIED' }], page: 0, size: 20, totalElements: 1, totalPages: 1 }
  })
  assert.equal(fixture.calls.length, count)
  await store.review().done; await flush()
  assert.equal(store.getSnapshot().record.description, updated.description)
  assert.equal(store.getSnapshot().confirmed, false); assert.equal(store.submit('verify'), null)
  store.confirm(true); await store.submit('verify').done; await flush()
  assert.equal(store.getSnapshot().success, 'verify')
  assert.equal(store.getSnapshot().review, null)
  assert.equal(fixture.calls.filter(call => call.init.method === 'POST').length, 2)
})
for (const sourceFailure of [true, false]) {
  test(`source ${sourceFailure ? 'request failure' : 'missing/legacy references'} blocks approval while recovery remains available`, async () => {
    const fixture = await ready('sites', 'VERIFIED'), { store } = fixture
    fixture.handle(path => {
      if (path === '/sources') {
        if (sourceFailure) throw new Error('Source metadata unavailable')
        return []
      }
      if (path.endsWith('/review')) return { ...envelope('sites', 'VERIFIED'), record: { ...record('sites', 'VERIFIED'), sourceIds: [-1, 12] } }
      return envelope('sites')
    })
    await store.review().done; await flush()
    assert.equal(store.getSnapshot().sourcesStatus, sourceFailure ? 'error' : 'ready')
    store.setReason('إصلاح المصادر'); store.confirm(true)
    await store.submit('reopen').done
    assert.equal(store.getSnapshot().record.verificationStatus, 'DRAFT')
  })
}
test('DRAFT approval is unavailable until all source metadata loads and a second confirmation follows source refresh', async () => {
  const fixture = await ready(), { store } = fixture
  fixture.handle(path => path === '/sources' ? [] : envelope('events'))
  await store.reloadSources().done; store.confirm(true)
  assert.equal(store.submit('verify'), null)
  fixture.handle(path => path === '/sources' ? [sourceDto] : envelope('events'))
  const task = store.reloadSources(); assert.equal(store.getSnapshot().confirmed, false)
  await task.done
  assert.equal(store.submit('verify'), null)
  assert.equal(fixture.calls.some(call => call.init.method === 'POST'), false)
})
test('confirmation during source loading cannot arm approval against metadata that has not been displayed', async () => {
  const fixture = await ready(), { store } = fixture, pending = deferred()
  fixture.handle(() => pending.promise)
  const sourceRead = store.reloadSources(); await flush()
  store.confirm(true)
  assert.equal(store.getSnapshot().confirmed, false)
  pending.resolve([sourceDto]); await sourceRead.done
  assert.equal(store.getSnapshot().sourcesStatus, 'ready')
  assert.equal(store.getSnapshot().confirmed, false)
  assert.equal(store.submit('verify'), null)
})
for (const change of ['village', 'module', 'record', 'blank-record']) {
  test(`${change} change immediately clears content/token/confirmation and cancels an obsolete review`, async () => {
    const fixture = await ready(), { store } = fixture, pending = deferred()
    let signal
    fixture.handle((path, options) => {
      if (path.endsWith('/review')) { signal = options.signal; return pending.promise }
      if (path === '/sources') return [sourceDto]
      const module = modules[routes.indexOf(path.split('/')[1])]
      return { content: [record(module, 'DRAFT', 4, options.query.villageId)], page: 0, size: 20, totalElements: 1, totalPages: 1 }
    })
    const old = store.review(); await flush()
    if (change === 'village') store.selectVillage('43')
    else if (change === 'module') store.selectModule('sites')
    else if (change === 'blank-record') store.selectRecord('')
    else { await store.reloadList().done; store.selectRecord('4') }
    assert.equal(signal.aborted, true)
    assert.equal(store.getSnapshot().review, null); assert.equal(store.getSnapshot().record, null)
    assert.equal(store.getSnapshot().confirmed, false); assert.equal(store.getSnapshot().page, 0)
    pending.resolve(envelope('events')); await old.done; await flush()
    assert.equal(store.getSnapshot().review, null)
  })
}
test('collection pages/filters reset selections and reject obsolete list results', async () => {
  const fixture = await ready('culture'), { store } = fixture, pending = deferred()
  let signal
  fixture.handle((path, options) => {
    if (path === '/cultural-heritage' && options.query.page === 1) { signal = options.signal; return pending.promise }
    if (path === '/cultural-heritage' && !options.query.heritageType) return {
      content: Array.from({ length: 20 }, (_, index) => record('culture', 'DRAFT', index + 1)),
      page: 0, size: 20, totalElements: 21, totalPages: 2 }
    return { content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 }
  })
  await store.reloadList().done; store.selectRecord('3')
  const old = store.page(1); await flush()
  assert.equal(store.getSnapshot().page, 1)
  assert.equal(store.getSnapshot().selectedId, '')
  const next = store.filter('FOOD', 'VERIFIED'); await next.done
  assert.equal(signal.aborted, true)
  pending.resolve({ content: [record('culture', 'DRAFT', 21)], page: 1, size: 20, totalElements: 21, totalPages: 2 })
  await old.done
  assert.deepEqual(store.getSnapshot().records.items, [])
  assert.equal(store.getSnapshot().selectedId, '')
  assert.equal(store.getSnapshot().review, null)
  assert.equal(store.getSnapshot().heritageType, 'FOOD')
  assert.equal(store.getSnapshot().page, 0)
  store.selectModule('events'); await flush()
  assert.equal(store.getSnapshot().heritageType, '')
})
for (const change of ['logout', 'role-loss', 'stale', 'replacement']) {
  test(`${change} redacts protected snapshots; route cleanup aborts GET/POST and suppresses late outcomes`, async () => {
    const fixture = await ready(), { store } = fixture, pending = deferred()
    let signal
    fixture.handle((_path, options) => { signal = options.signal; return pending.promise })
    store.confirm(true); const post = store.submit('verify'); await flush()
    const previous = fixture.getSession()
    fixture.session(change === 'logout' ? { status: 'anonymous' } : change === 'replacement' ? admin()
      : change === 'stale' ? { ...previous, rolesStale: true } : { ...previous, user: { ...previous.user, roles: ['EDITOR'] } })
    assert.equal(store.getSnapshot().record, null); assert.equal(store.getSnapshot().review, null)
    store.dispose() // React unmounts the role-guarded workspace; disposal cancels the transport.
    assert.equal(signal.aborted, true)
    pending.resolve(envelope('events', 'VERIFIED')); await post.done
    assert.equal(store.getSnapshot().success, null)
    assert.equal(store.getSnapshot().record, null)
  })
}
test('selection change binds the POST to its original token/record and never transfers success to another record', async () => {
  const fixture = await ready(), { store } = fixture, pending = deferred()
  let signal, body
  fixture.handle((path, options) => {
    if (path.endsWith('/verify')) { signal = options.signal; body = options.body; return pending.promise }
    if (path === '/sources') return [sourceDto]
    return { content: [record('events', 'DRAFT', 4, 43)], page: 0, size: 20, totalElements: 1, totalPages: 1 }
  })
  store.confirm(true); const post = store.submit('verify'); await flush()
  await store.selectVillage('43').done; store.selectRecord('4')
  assert.equal(signal.aborted, true); assert.equal(body.reviewToken, envelope('events').reviewToken)
  pending.resolve(envelope('events', 'VERIFIED')); await post.done
  assert.equal(store.getSnapshot().villageId, '43'); assert.equal(store.getSnapshot().selectedId, '4')
  assert.equal(store.getSnapshot().success, null); assert.equal(store.getSnapshot().record, null)
})
test('unmount before the queued read prevents HTTP and cleanup/restart remains safe', async () => {
  const fixture = serviceFixture(), store = createHeritageAdminState(fixture.service)
  store.start(); const task = store.selectVillage('42'); store.dispose(); await task.done
  assert.equal(fixture.calls.length, 0)
  store.start(); await store.selectVillage('42').done
  assert.equal(store.getSnapshot().listStatus, 'ready')
})
for (const status of [401, 403]) {
  test(`HTTP ${status} revokes this service, clears all protected state and cancels other pending reads`, async () => {
    const fixture = await ready(), { store } = fixture, pending = deferred()
    let sourceSignal
    fixture.handle((path, options) => {
      if (path === '/sources') { sourceSignal = options.signal; return pending.promise }
      throw Object.assign(new Error('Access denied'), { status })
    })
    const oldSource = store.reloadSources(); await flush()
    await assert.rejects(fixture.service.review('events', '42', '3'), { status })
    assert.equal(fixture.service.permissions().read, false)
    assert.equal(sourceSignal.aborted, true)
    assert.equal(store.getSnapshot().record, null); assert.equal(store.getSnapshot().review, null)
    assert.equal(store.getSnapshot().records, null)
    pending.resolve([sourceDto]); await oldSource.done
    assert.equal(store.getSnapshot().sources, null)
  })
}
