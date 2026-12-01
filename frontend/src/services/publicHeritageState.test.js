import assert from 'node:assert/strict'
import test from 'node:test'
import { createPublicHeritageState } from './publicHeritageState.js'

const sections = ['historicalOverview', 'historicalEvents', 'heritageSites', 'culturalHeritage']
const result = (section, page = 0, totalPages = 3) => section === 'historicalOverview' ? { overview: 'نبذة' }
  : { page, size: 20, totalElements: totalPages * 20, totalPages, items: [], empty: true }
function deferred() {
  let resolve, reject
  const promise = new Promise((yes, no) => { resolve = yes; reject = no })
  return { promise, resolve, reject }
}

test('four independent loading/result/error states; retry issues only the failed section GET', async t => {
  let fail = true
  const service = { getSection: t.mock.fn(async (_id, section, options) => {
    if (section === 'heritageSites' && fail) throw new Error('Network failure')
    return result(section, options.page)
  }) }
  const stores = sections.map(section => createPublicHeritageState(service, '42', section))
  for (const store of stores) assert.deepEqual(store.getSnapshot(), { status: 'loading', page: 0, data: null, error: null })
  await Promise.all(stores.map(store => store.load().done))
  assert.deepEqual(stores.map(store => store.getSnapshot().status), ['ready', 'ready', 'error', 'ready'])
  assert.equal(stores[2].getSnapshot().data, null)
  fail = false; await stores[2].retry().done
  assert.deepEqual(stores.map(store => store.getSnapshot().status), ['ready', 'ready', 'ready', 'ready'])
  assert.deepEqual(service.getSection.mock.calls.map(call => call.arguments[1]), [...sections, 'heritageSites'])
  for (const store of stores) store.dispose()
})
test('collection pages are independent, retain server totals and block invalid navigation', async t => {
  const service = { getSection: t.mock.fn(async (_id, section, { page }) => result(section, page)) }
  const stores = sections.map(section => createPublicHeritageState(service, '42', section))
  await Promise.all(stores.map(store => store.load().done))
  for (const store of stores) for (const page of [-1, 0, 3, 1.5, '1']) assert.equal(store.goToPage(page), null)
  assert.equal(stores[0].goToPage(1), null)
  await stores[1].goToPage(1).done
  assert.deepEqual(stores.map(store => store.getSnapshot().page), [0, 1, 0, 0])
  await stores[2].goToPage(2).done
  assert.deepEqual(stores.map(store => store.getSnapshot().page), [0, 1, 2, 0])
  assert.deepEqual(stores[2].getSnapshot().data, result('heritageSites', 2))
  assert.equal(service.getSection.mock.callCount(), 6)
})
for (const section of sections) {
  test(`${section}: village replacement resets page/data and cancels/suppresses obsolete responses`, async t => {
    const pending = deferred(), signals = []
    const service = { getSection: t.mock.fn(async (id, key, options) => {
      signals.push(options.signal)
      return id === '42' ? pending.promise : result(key, options.page)
    }) }
    const oldStore = createPublicHeritageState(service, '42', section)
    const old = oldStore.load(); await Promise.resolve()
    oldStore.dispose()
    assert.equal(signals[0].aborted, true)
    const current = createPublicHeritageState(service, '43', section)
    assert.deepEqual(current.getSnapshot(), { status: 'loading', page: 0, data: null, error: null })
    await current.load().done
    const ready = current.getSnapshot()
    pending.resolve(result(section, 2)); await old.done
    assert.equal(current.getSnapshot(), ready)
    assert.equal(oldStore.getSnapshot().data, null)
    assert.equal(current.getSnapshot().page, 0)
  })
}
for (const section of sections.filter(key => key !== 'historicalOverview')) {
  test(`${section}: leaving a later page discards its records and restarts the next village at page zero`, async t => {
    const service = { getSection: t.mock.fn(async (_id, key, { page }) => result(key, page)) }
    const old = createPublicHeritageState(service, '42', section)
    await old.load().done; await old.goToPage(2).done
    assert.equal(old.getSnapshot().page, 2)
    assert.notEqual(old.getSnapshot().data, null)
    old.dispose()
    const next = createPublicHeritageState(service, '43', section)
    assert.deepEqual(next.getSnapshot(), { status: 'loading', page: 0, data: null, error: null })
    assert.equal(old.getSnapshot().data, null)
    await next.load().done
    assert.equal(next.getSnapshot().data.page, 0)
    assert.deepEqual(service.getSection.mock.calls.map(call => [call.arguments[0], call.arguments[2].page]),
      [['42', 0], ['42', 2], ['43', 0]])
  })
}
test('page changes clear previous content immediately and stale errors cannot overwrite a later result', async () => {
  const pending = deferred(), signals = []
  const service = { getSection: async (_id, section, { page, signal }) => {
    signals.push(signal)
    return page === 1 ? pending.promise : result(section, page)
  } }
  const store = createPublicHeritageState(service, '42', 'historicalEvents')
  await store.load().done
  const first = store.goToPage(1); await Promise.resolve()
  assert.equal(store.getSnapshot().status, 'loading'); assert.equal(store.getSnapshot().data, null)
  assert.equal(store.goToPage(2), null) // Buttons are unavailable while loading.
  const next = store.load(2); await next.done
  assert.equal(signals[1].aborted, true)
  pending.reject(new Error('Obsolete page failed')); await first.done
  assert.equal(store.getSnapshot().page, 2); assert.equal(store.getSnapshot().status, 'ready')
})
test('out-of-range totals allow an explicit return to first page without hidden automatic requests', async t => {
  const service = { getSection: t.mock.fn(async (_id, section, { page }) => result(section, page, page ? 0 : 3)) }
  const store = createPublicHeritageState(service, '42', 'heritageSites')
  await store.load().done; await store.goToPage(2).done
  assert.equal(store.getSnapshot().data.totalPages, 0)
  assert.equal(service.getSection.mock.callCount(), 2)
  assert.equal(store.goToPage(1), null)
  await store.goToPage(0).done
  assert.equal(store.getSnapshot().page, 0)
})
test('immediate unmount prevents HTTP, subscriptions unsubscribe, and StrictMode setup can restart safely', async t => {
  const service = { getSection: t.mock.fn(async (_id, section) => result(section)) }
  const store = createPublicHeritageState(service, '42', 'culturalHeritage'), listener = t.mock.fn()
  const unsubscribe = store.subscribe(listener)
  const cancelled = store.load(); store.dispose(); await cancelled.done
  assert.equal(service.getSection.mock.callCount(), 0)
  assert.equal(listener.mock.callCount(), 2)
  unsubscribe(); await store.load().done
  assert.equal(store.getSnapshot().status, 'ready'); assert.equal(listener.mock.callCount(), 2)
})
test('retry retains only the failed collection page and size, without retrying successful sections', async t => {
  let fail = false
  const service = { getSection: t.mock.fn(async (_id, section, options) => {
    if (fail) throw new TypeError('Malformed response')
    return result(section, options.page)
  }) }
  const store = createPublicHeritageState(service, '42', 'culturalHeritage')
  assert.equal(store.retry(), null)
  await store.load().done; fail = true; await store.goToPage(2).done
  assert.equal(store.getSnapshot().status, 'error'); assert.equal(store.getSnapshot().data, null)
  fail = false; await store.retry().done
  assert.equal(store.getSnapshot().page, 2)
  const options = service.getSection.mock.calls.at(-1).arguments[2]
  assert.equal(options.page, 2); assert.equal(options.size, 20)
})
