import assert from 'node:assert/strict'
import test from 'node:test'
import { createApiClient } from './apiClient.js'
import { createPublicHeritageService, publicHeritageService } from './publicHeritageService.js'
import { publicVillageCapabilities, publicVillageSectionCapabilities } from './villageMode.js'
import { createAuthSession } from './authSession.js'
import { createAuthService } from './authService.js'

const sections = { historicalOverview: ['historical-overview', { overview: null }],
  historicalEvents: ['historical-events', { content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 }],
  heritageSites: ['heritage-sites', { content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 }],
  culturalHeritage: ['cultural-heritage', { content: [], page: 0, size: 20, totalElements: 0, totalPages: 0 }] }
const json = dto => new Response(JSON.stringify(dto))

for (const [section, [path, dto]] of Object.entries(sections)) {
  test(`${section}: exact anonymous GET, query allowlist, signal and credential isolation`, async t => {
    const controller = new AbortController()
    const fetchImpl = t.mock.fn(async (url, init) => {
      assert.equal(url, `/api/v1/public/villages/42/${path}${section === 'historicalOverview' ? '' : '?page=0&size=20'}`)
      assert.equal(init.method, 'GET'); assert.equal(init.credentials, 'omit')
      assert.equal(init.signal, controller.signal); assert.equal(init.body, undefined)
      assert.equal(init.headers.has('Authorization'), false); assert.equal(init.headers.has('Cookie'), false)
      assert.equal(init.headers.get('Accept'), 'application/json')
      return json(dto)
    })
    const service = createPublicHeritageService({ mode: 'api', request: createApiClient({ fetchImpl }) })
    const result = await service.getSection('42', section, { signal: controller.signal })
    assert.equal(section === 'historicalOverview' ? result.overview : result.empty, section === 'historicalOverview' ? null : true)
    assert.equal(fetchImpl.mock.callCount(), 1)
  })
  test(`${section}: rejects invalid IDs/options before HTTP and cannot use protected routes`, async t => {
    const request = t.mock.fn(() => assert.fail('Invalid request must not reach HTTP'))
    const service = createPublicHeritageService({ mode: 'api', request })
    for (const id of ['', '0', '-1', '01', '1.5', '1e2', 'battir', '42/x', ' 42', '9007199254740992', null, 42])
      await assert.rejects(service.getSection(id, section), { code: 'INVALID_VILLAGE_ID' })
    for (const options of [{ token: 'private' }, { headers: { Authorization: 'Bearer private' } },
      { credentials: 'include' }, { method: 'POST' }, { query: { sourceId: 2 } }, { sourceId: 2 },
      { verificationStatus: 'DRAFT' }, { reviewerId: 1 }, { sort: 'id' }, { sortDir: 'desc' }, { size: 101 }])
      await assert.rejects(service.getSection('42', section, options), TypeError)
    if (section === 'historicalOverview') await assert.rejects(service.getSection('42', section, { page: 0 }), TypeError)
    else for (const options of [{ page: -1 }, { page: '0' }, { page: 2147483647, size: 20 }])
      await assert.rejects(service.getSection('42', section, options), TypeError)
    assert.equal(request.mock.callCount(), 0)
  })
  test(`${section}: HTTP, network, HTML and malformed DTO failures never trigger a second/fallback request`, async t => {
    for (const status of [400, 401, 403, 404, 409, 429, 500, 503]) {
      const fetchImpl = t.mock.fn(async () => new Response('{"message":"private details"}', { status }))
      const service = createPublicHeritageService({ mode: 'api', request: createApiClient({ fetchImpl }) })
      await assert.rejects(service.getSection('42', section), { kind: 'http', status })
      assert.equal(fetchImpl.mock.callCount(), 1)
    }
    for (const [response, expected] of [
      [() => { throw new Error('Network failure') }, { kind: 'network' }],
      [() => new Response('<html>fallback</html>'), { kind: 'malformed-response' }],
      [() => json({ ...dto, sourceId: 99 }), TypeError], [() => json(null), TypeError],
    ]) {
      const fetchImpl = t.mock.fn(response)
      const service = createPublicHeritageService({ mode: 'api', request: createApiClient({ fetchImpl }) })
      await assert.rejects(service.getSection('42', section), expected)
      assert.equal(fetchImpl.mock.callCount(), 1)
    }
  })
  test(`${section}: cancellation is honored before transport and after a transport that ignores abort`, async t => {
    const controller = new AbortController()
    const request = t.mock.fn(async () => { controller.abort(); return dto })
    const service = createPublicHeritageService({ mode: 'api', request })
    await assert.rejects(service.getSection('42', section, { signal: controller.signal }), error => error === controller.signal.reason)
    await assert.rejects(service.getSection('42', section, { signal: controller.signal }), error => error === controller.signal.reason)
    assert.equal(request.mock.callCount(), 1)
  })
}

test('only four explicit section capabilities were added; mock remains the default and richSections stays false', async t => {
  assert.equal(publicHeritageService.mode, 'mock')
  assert.deepEqual(publicVillageSectionCapabilities, { population: true, historicalOverview: true,
    historicalEvents: true, heritageSites: true, culturalHeritage: true })
  assert.equal(publicVillageCapabilities.richSections, false)
  const request = t.mock.fn(() => assert.fail('Mock mode must not make requests'))
  const service = createPublicHeritageService({ request })
  for (const section of Object.keys(sections)) {
    assert.equal(service.supports(section), false)
    await assert.rejects(service.getSection('42', section), { code: 'INVALID_MODE' })
  }
  assert.equal(request.mock.callCount(), 0)
})
test('disabled capability and identity gates cannot be bypassed by mode selection or section names', async t => {
  const request = t.mock.fn(() => assert.fail('Unapproved capabilities must not request HTTP'))
  for (const section of Object.keys(sections)) {
    const service = createPublicHeritageService({ mode: 'api', request,
      capabilities: { ...publicVillageSectionCapabilities, [section]: false } })
    assert.equal(service.supports(section), false)
    await assert.rejects(service.getSection('42', section), { code: 'UNAVAILABLE_SECTION' })
    const noIdentity = createPublicHeritageService({ mode: 'api', identityVerified: false, request })
    await assert.rejects(noIdentity.getSection('42', section), { code: 'PUBLIC_CONTRACTS_UNCONFIRMED' })
  }
  const service = createPublicHeritageService({ mode: 'api', request })
  for (const section of ['__proto__', 'agriculture', 'community', 'review', 'verify', 'reopen', 'events'])
    await assert.rejects(service.getSection('42', section), { code: 'UNAVAILABLE_SECTION' })
  assert.equal(request.mock.callCount(), 0)
})
test('collection requests preserve server ordering with only explicit page and size', async () => {
  const records = ['ثانٍ زمنيًا', 'أول زمنيًا'].map(title => ({ title, description: 'نص', eventDate: null,
    yearFrom: null, yearTo: null, datePrecision: 'UNKNOWN' }))
  const service = createPublicHeritageService({ mode: 'api', request: async (path, options) => {
    assert.equal(path, '/public/villages/42/historical-events')
    assert.deepEqual(options.query, { page: 2, size: 2 })
    assert.deepEqual(Object.keys(options), ['query', 'signal'])
    return { content: records, page: 2, size: 2, totalElements: 6, totalPages: 3 }
  } })
  assert.deepEqual((await service.getSection('42', 'historicalEvents', { page: 2, size: 2 })).items, records)
})

for (const roles of [[], ['VIEWER'], ['EDITOR'], ['ADMIN']]) {
  test(`public sections remain anonymous before/during/after ${roles.join('/') || 'empty role'} login`, async t => {
    const calls = []
    const client = createApiClient({ fetchImpl: async (url, init) => {
      calls.push(url)
      if (url.endsWith('/login')) return json({ accessToken: 'private-token', tokenType: 'Bearer', expiresIn: 600 })
      if (url.endsWith('/auth/me')) {
        assert.equal(init.headers.get('Authorization'), 'Bearer private-token')
        return json({ username: 'member', roles })
      }
      assert.equal(init.headers.has('Authorization'), false); assert.equal(init.credentials, 'omit')
      const entry = Object.values(sections).find(([path]) => url.split('?')[0].endsWith(`/${path}`))
      assert.ok(entry); return json(entry[1])
    } })
    const session = createAuthSession({ service: createAuthService({ request: client }) })
    t.after(() => session.dispose())
    const service = createPublicHeritageService({ mode: 'api', request: client })
    for (const section of Object.keys(sections)) await service.getSection('42', section)
    await session.login({ username: 'member', password: 'test-only' })
    for (const section of Object.keys(sections)) await service.getSection('42', section)
    assert.equal(session.getSnapshot().status, 'authenticated')
    session.logout()
    for (const section of Object.keys(sections)) await service.getSection('42', section)
    assert.equal(calls.filter(url => url.includes('/public/')).length, 12)
  })
}
