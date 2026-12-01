import assert from 'node:assert/strict'
import test from 'node:test'
import { createHeritageAdminService } from './heritageAdminService.js'
import { heritageAdminPermission } from './heritageAdminAccess.js'
import { authAccessDecision, memberRoutes, safeAuthReturnTo } from './authAccess.js'
import { createApiClient } from './apiClient.js'
import { createAuthService } from './authService.js'
import { createAuthSession } from './authSession.js'
import { modules, routes, token, envelope, record, admin, serviceFixture, deferred } from './heritageAdminTestSupport.js'

for (const [index, module] of modules.entries()) {
  test(`${module}: review, verify and recovery use exact protected URLs, selected identities and bodies`, async () => {
    const fixture = serviceFixture()
    const reviewed = await fixture.service.review(module, '42', '3')
    assert.deepEqual(reviewed, envelope(module))
    assert.equal((await fixture.service.mutate(module, '42', '3', 'verify', reviewed)).record.verificationStatus, 'VERIFIED')
    const verified = await fixture.service.review(module, '42', '3')
    assert.equal((await fixture.service.mutate(module, '42', '3', 'reopen', verified, '  إصلاح المصادر  ')).record.verificationStatus, 'DRAFT')
    assert.deepEqual(fixture.calls.map(call => [call.path, call.init.method ?? 'GET', call.init.body]), [
      [`/${routes[index]}/3/review`, 'GET', undefined], [`/${routes[index]}/3/verify`, 'POST', { reviewToken: token }],
      [`/${routes[index]}/3/review`, 'GET', undefined], [`/${routes[index]}/3/reopen`, 'POST', { reviewToken: token, reason: '  إصلاح المصادر  ' }],
    ])
  })
  test(`${module}: list API filters by village, page and size without public/protected fallback`, async () => {
    const fixture = serviceFixture()
    const result = await fixture.service.list(module, '42', { page: 1 })
    assert.equal(result.page, 1)
    assert.deepEqual(fixture.calls[0], { path: `/${routes[index]}`, init: { query: { page: 1, size: 20, villageId: 42 }, signal: undefined } })
    fixture.handle(() => { throw Object.assign(new Error('failure'), { status: 409 }) })
    await assert.rejects(fixture.service.mutate(module, '42', '3', 'verify', envelope(module)), { status: 409 })
    assert.equal(fixture.calls.length, 2)
    assert.equal(fixture.calls.some(call => call.path.startsWith('/public')), false)
  })
  test(`${module}: malformed tokens/identities/responses and unsupported transitions fail safely`, async () => {
    const fixture = serviceFixture()
    for (const review of [{ ...envelope(module), reviewToken: token + '\n' }, envelope(modules[(index + 1) % 4]),
      { ...envelope(module), record: record(module, 'DRAFT', 9) }])
      await assert.rejects(fixture.service.mutate(module, '42', '3', 'verify', review), TypeError)
    for (const id of ['0', '-1', '01', 'x', '9007199254740992']) await assert.rejects(fixture.service.review(module, '42', id), TypeError)
    await assert.rejects(fixture.service.mutate(module, '42', '3', 'verify', envelope(module, 'VERIFIED')), TypeError)
    assert.equal(fixture.calls.length, 0)
    for (const dto of [null, { ...envelope(module), extra: null }, { ...envelope(module), record: record(module, 'VERIFIED', 3, 99) }, envelope(module)]) {
      fixture.handle(() => dto)
      await assert.rejects(fixture.service.mutate(module, '42', '3', 'verify', envelope(module)), TypeError)
    }
    assert.equal(fixture.calls.length, 4) // One POST per attempt; no token-refresh GET or retry.
  })
  test(`${module}: cancellation and session replacement suppress late review/mutation data`, async () => {
    const fixture = serviceFixture(), pending = deferred(), controller = new AbortController()
    fixture.handle(() => pending.promise)
    const read = fixture.service.review(module, '42', '3', { signal: controller.signal })
    controller.abort(); pending.resolve(envelope(module))
    await assert.rejects(read, error => error === controller.signal.reason)
    const next = deferred(); fixture.handle(() => next.promise)
    const post = fixture.service.mutate(module, '42', '3', 'verify', envelope(module))
    fixture.session(admin()); next.resolve(envelope(module, 'VERIFIED'))
    await assert.rejects(post, { code: 'AUTH_REQUIRED' })
    const replacement = createHeritageAdminService({ mode: 'api', getSession: fixture.getSession, request: async () => envelope(module) })
    assert.notEqual(replacement.instanceKey, fixture.service.instanceKey)
    await assert.rejects(fixture.service.review(module, '42', '3'), { code: 'AUTH_REQUIRED' })
    assert.equal(fixture.calls.length, 2)
  })
}

for (const roles of [[], ['VIEWER'], ['EDITOR'], ['VIEWER', 'EDITOR'], ['ADMIN']]) {
  test(`effective roles ${roles.join('/') || 'none'} govern route and all new service operations; ADMIN alone suffices`, async () => {
    const fixture = serviceFixture(), session = { ...admin(), user: { username: 'ADMIN', roles, rolesVerified: true } }
    fixture.session(session)
    const service = createHeritageAdminService({ mode: 'api', request: async () => envelope('events'), getSession: () => session })
    const allowed = roles.includes('ADMIN'), route = memberRoutes.find(route => route.to === '/heritage-verification')
    assert.ok(route); assert.deepEqual(route.requiredRoles, ['ADMIN'])
    assert.equal(authAccessDecision(session, route), allowed ? 'allow' : 'forbidden')
    assert.equal(heritageAdminPermission(session, { mode: 'api' }).read, allowed)
    if (allowed) assert.deepEqual(await service.review('events', '42', '3'), envelope('events'))
    else for (const operation of [() => service.review('events', '42', '3'),
      () => service.mutate('events', '42', '3', 'verify', envelope('events')), () => service.list('events', '42'),
      () => service.sources(), () => service.villages()]) await assert.rejects(operation(), { code: 'AUTH_REQUIRED' })
  })
}
for (const patch of [{ status: 'anonymous' }, { checking: true }, { rolesStale: true }, { expiresAt: 1 },
  { user: { username: 'ADMIN', roles: null, rolesVerified: false } }, { user: { username: 'ADMIN', roles: ['ADMIN'], rolesVerified: false } }]) {
  test(`unavailable/stale effective-role state ${Object.keys(patch)} sends no protected request`, async () => {
    const session = { ...admin(), ...patch }
    let calls = 0
    const service = createHeritageAdminService({ mode: 'api', getSession: () => session, request: async () => { calls++ } })
    assert.equal(service.permissions().read, false)
    await assert.rejects(service.review('events', '42', '3'), { code: 'AUTH_REQUIRED' })
    assert.equal(calls, 0)
  })
}
test('mock, invalid mode and disabled capability never simulate success or request public data', async () => {
  for (const options of [{ mode: 'mock' }, { mode: 'invalid' }, { mode: 'api', capability: false }]) {
    let calls = 0
    const service = createHeritageAdminService({ ...options, getSession: admin, request: async () => { calls++ } })
    await assert.rejects(service.review('events', '42', '3'), { code: 'AUTH_REQUIRED' })
    await assert.rejects(service.mutate('events', '42', '3', 'verify', envelope('events')), { code: 'AUTH_REQUIRED' })
    assert.equal(calls, 0)
  }
  assert.equal(safeAuthReturnTo('/heritage-verification'), '/heritage-verification')
})
test('Cultural Heritage supports only actual type/status filters and sources use the existing protected catalogue', async () => {
  const fixture = serviceFixture()
  fixture.status('VERIFIED')
  await fixture.service.list('culture', '42', { heritageType: 'CRAFT', verificationStatus: 'VERIFIED' })
  assert.deepEqual(fixture.calls[0].init.query, { page: 0, size: 20, villageId: 42, heritageType: 'CRAFT', verificationStatus: 'VERIFIED' })
  assert.equal((await fixture.service.sources())[0].backendId, 12)
  assert.equal(fixture.calls[1].path, '/sources')
  for (const args of [['events', { heritageType: 'CRAFT' }], ['culture', { verificationStatus: 'UNKNOWN' }]])
    await assert.rejects(fixture.service.list(args[0], '42', args[1]), TypeError)
  assert.equal(fixture.calls.length, 2)
})
test('paged village search uses the protected active-village contract with deterministic ordering', async () => {
  const session = admin()
  const service = createHeritageAdminService({ mode: 'api', getSession: () => session, request: async (path, options) => {
    assert.equal(path, '/villages')
    assert.deepEqual(options.query, { page: 2, size: 20, search: 'قرية', sortBy: 'id', sortDir: 'asc' })
    return { content: [], number: 2, size: 20, totalElements: 0, totalPages: 0, numberOfElements: 0,
      first: false, last: true, hasNext: false, hasPrevious: true, empty: true }
  } })
  assert.equal((await service.villages({ page: 2, search: 'قرية' })).outOfRange, true)
  await assert.rejects(service.villages({ search: 'x'.repeat(181) }), TypeError)
})
test('real auth-session client adds only its current Bearer token and preserves HTTP errors without retry', async t => {
  const calls = []
  let status = 200
  const client = createApiClient({ fetchImpl: async (url, init) => {
    calls.push({ url, init })
    if (url.endsWith('/login')) return new Response(JSON.stringify({ accessToken: 'session-token', tokenType: 'Bearer', expiresIn: 600 }))
    assert.equal(init.headers.get('Authorization'), 'Bearer session-token'); assert.equal(init.credentials, 'omit')
    if (url.endsWith('/auth/me')) return new Response(JSON.stringify({ username: 'member', roles: ['ADMIN'] }))
    if (status !== 200) return new Response('{"message":"private"}', { status })
    const action = url.split('/').at(-1), module = modules[routes.indexOf(url.split('/')[3])]
    if (action === 'verify') assert.deepEqual(JSON.parse(init.body), { reviewToken: token })
    return new Response(JSON.stringify(envelope(module, action === 'verify' ? 'VERIFIED' : 'DRAFT')))
  } })
  const auth = createAuthSession({ service: createAuthService({ request: client }) }); t.after(() => auth.dispose())
  await auth.login({ username: 'member', password: 'test-only' })
  let service = createHeritageAdminService({ mode: 'api', request: auth.request, getSession: auth.getSnapshot })
  const review = await service.review('events', '42', '3')
  await service.mutate('events', '42', '3', 'verify', review)
  for (status of [400, 404, 409, 500, 403]) {
    const before = calls.length
    await assert.rejects(service.review('events', '42', '3'), { status })
    assert.equal(calls.length, before + 1)
  }
  assert.equal(service.permissions().read, false)
  await auth.refreshProfile()
  service = createHeritageAdminService({ mode: 'api', request: auth.request, getSession: auth.getSnapshot })
  status = 401
  await assert.rejects(service.review('events', '42', '3'), { status: 401 })
  assert.equal(auth.getSnapshot().status, 'anonymous')
  const before = calls.length
  await assert.rejects(service.review('events', '42', '3'), { code: 'AUTH_REQUIRED' })
  assert.equal(calls.length, before)
})
