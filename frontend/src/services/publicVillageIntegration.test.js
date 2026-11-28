import assert from 'node:assert/strict'
import test from 'node:test'
import { createApiClient } from './apiClient.js'
import { createAuthService } from './authService.js'
import { createAuthSession } from './authSession.js'
import { createVillageExplorerService } from './villageExplorerService.js'
import { createVillageDetailsService } from './villageDetailsService.js'
import { createSourcesService } from './sourcesService.js'
import { readExplorerQuery } from './explorerQuery.js'
import { createVillageMapService } from './villageMapService.js'
import { createVillageHomeService, homeSearchLocation } from './villageHomeService.js'

const dto = { id: 42, nameAr: 'Synthetic village', nameEn: null, governorateId: 2, localAuthorityId: null, latitude: 31, longitude: 35 }
const detailDto = { ...dto, nameOrigin: null, locationDescription: 'Synthetic location', elevationM: -430.25, areaKm2: 1.125 }
const page = { content: [dto], number: 0, size: 6, totalElements: 1, totalPages: 1, numberOfElements: 1,
  first: true, last: true, hasNext: false, hasPrevious: false, empty: false }
const json = value => new Response(JSON.stringify(value))

for (const roles of [['VIEWER'], ['EDITOR'], ['ADMIN'], ['VIEWER', 'ADMIN'], []]) {
  test(`public requests remain token-free before login, during ${roles.join('/') || 'empty roles'}, and after logout`, async t => {
    const calls = []
    let publicStatus = 200
    const client = createApiClient({ fetchImpl: async (url, init) => {
      calls.push({ url, init })
      if (url === '/api/v1/auth/login') return json({ accessToken: 'simulated-token', tokenType: 'Bearer', expiresIn: 600 })
      if (url === '/api/v1/auth/me') {
        assert.equal(init.headers.get('Authorization'), 'Bearer simulated-token')
        return json({ username: 'synthetic', roles })
      }
      assert.ok(url.startsWith('/api/v1/public/villages'))
      assert.equal(init.headers.has('Authorization'), false)
      assert.equal(init.credentials, 'omit')
      if (publicStatus !== 200) return new Response('', { status: publicStatus })
      return json(url.includes('/42') ? detailDto : page)
    } })
    const store = createAuthSession({ service: createAuthService({ request: client }) })
    t.after(() => store.dispose())
    const listing = createVillageExplorerService({ mode: 'api', request: client })
    const details = createVillageDetailsService({ mode: 'api', request: client })
    await listing.listVillages()
    await store.login({ username: 'synthetic', password: 'simulated-password' })
    assert.equal((await details.getVillage('42')).backendId, 42)
    await listing.listVillages()
    publicStatus = 401
    await assert.rejects(details.getVillage('42'), { status: 401 })
    assert.equal(store.getSnapshot().status, 'authenticated') // Public transport does not alter the private session.
    store.logout()
    publicStatus = 200
    await details.getVillage('42')
    assert.equal(calls.filter(call => call.url.includes('/public/')).length, 5)
  })
}

test('public identity availability never grants source permission to anonymous, empty-role or revoked profiles', async t => {
  let currentRoles = ['ADMIN']
  const calls = []
  const client = createApiClient({ fetchImpl: async (url, init) => {
    calls.push({ url, init })
    if (url.endsWith('/login')) return json({ accessToken: 'simulated-token', tokenType: 'Bearer', expiresIn: 600 })
    if (url.endsWith('/auth/me')) return json({ username: 'synthetic', roles: currentRoles })
    if (url === '/api/v1/public/villages/42') return json(detailDto)
    assert.fail(`Denied source operation sent HTTP: ${url}`)
  } })
  const store = createAuthSession({ service: createAuthService({ request: client }) })
  t.after(() => store.dispose())
  assert.equal((await createVillageDetailsService({ mode: 'api', request: client }).getVillage('42')).backendId, 42)
  const options = { request: store.request, getSession: store.getSnapshot }
  const anonymous = createSourcesService(options)
  await assert.rejects(anonymous.villageSources('42'))
  await store.login({ username: 'synthetic', password: 'simulated-password' })
  const old = createSourcesService(options)
  currentRoles = []
  await store.refreshProfile()
  const revoked = createSourcesService(options), before = calls.length
  await assert.rejects(old.villageSources('42'))
  await assert.rejects(revoked.villageSources('42'))
  await assert.rejects(revoked.link('42', '12', null))
  store.logout()
  await assert.rejects(old.villageSources('42'))
  assert.equal(calls.length, before)
})

test('basic browse, identity, and the approved public population section are independent', async t => {
  const calls = []
  const request = t.mock.fn(async path => {
    calls.push(path)
    if (path === '/public/governorates') return [{ id: 2, nameAr: 'Governorate', nameEn: null }]
    if (path === '/public/villages/42/population-records') return {
      content: [{ referenceYear: 2022, referenceDate: '2022-06-01', populationCount: 1250 }],
      page: 0, size: 20, totalElements: 1, totalPages: 1,
    }
    return path.endsWith('/42') ? detailDto : page
  })
  const browse = createVillageExplorerService({ mode: 'api', browsingVerified: true, request })
  const noIdentity = createVillageDetailsService({ mode: 'api', identityVerified: false, request })
  await browse.listVillages()
  await assert.rejects(noIdentity.getVillage('42'), { code: 'PUBLIC_CONTRACTS_UNCONFIRMED' })
  const noBrowse = createVillageExplorerService({ mode: 'api', browsingVerified: false, request })
  const identity = createVillageDetailsService({ mode: 'api', identityVerified: true, request })
  await identity.getVillage('42')
  await assert.rejects(noBrowse.listVillages(), { code: 'PUBLIC_CONTRACTS_UNCONFIRMED' })
  assert.equal((await identity.getGovernorates())[0].name, 'Governorate')
  assert.equal((await identity.listSection('42', 'population')).items[0].populationCount, 1250)
  assert.deepEqual(calls, ['/public/villages', '/public/villages/42', '/public/governorates',
    '/public/villages/42/population-records'])
})

test('Details accepts eleven fields while Explorer and Map still reject detail-shaped collection rows', async t => {
  let expandedCollection = false
  const request = t.mock.fn(async (path, options) => {
    if (path === '/public/villages/42') return detailDto
    assert.equal(path, '/public/villages')
    return { ...page, size: options.query.size, content: [expandedCollection ? detailDto : dto] }
  })
  const listing = createVillageExplorerService({ mode: 'api', request })
  const map = createVillageMapService({ mode: 'api', request })
  const details = createVillageDetailsService({ mode: 'api', request })
  for (const result of [await listing.listVillages(), await map.listVillages()]) {
    assert.equal(result.items[0].backendId, 42)
    for (const field of ['nameOrigin', 'locationDescription', 'elevationM', 'areaKm2']) {
      assert.equal(Object.hasOwn(result.items[0], field), false)
    }
  }
  const detail = await details.getVillage('42')
  assert.equal(detail.locationDescription, detailDto.locationDescription)
  assert.equal(detail.elevationM, detailDto.elevationM)
  expandedCollection = true
  await assert.rejects(listing.listVillages(), TypeError)
  await assert.rejects(map.listVillages(), TypeError)
  assert.equal(request.mock.callCount(), 5)
})

for (const sortBy of ['createdAt', 'updatedAt']) {
  test(`obsolete URL sort ${sortBy} and editorial query keys never reach the public endpoint`, async t => {
    const request = t.mock.fn(async (path, options) => {
      assert.equal(path, '/public/villages')
      assert.equal(options.query.sortBy, 'id')
      assert.equal(options.query.governorateId, 2)
      assert.equal(options.query.localAuthorityId, 7)
      for (const field of ['status', 'createdAt', 'updatedAt', 'population']) assert.equal(Object.hasOwn(options.query, field), false)
      return page
    })
    const options = readExplorerQuery(new URLSearchParams({ sortBy, status: 'DRAFT', createdAt: 'x', updatedAt: 'y', governorateId: '2', localAuthorityId: '7' }))
    await createVillageExplorerService({ mode: 'api', request }).listVillages(options)
    assert.equal(request.mock.callCount(), 1)
  })
}

for (const [query, expected] of [['\u001c abc \u3000', 'abc'], ['\u00a0abc\u00a0', '\u00a0abc\u00a0'], ['100%_!', '100%_!']]) {
  test(`public search preserves backend literal whitespace and wildcard semantics ${JSON.stringify(query)}`, async () => {
    const service = createVillageExplorerService({ mode: 'api', request: async (_path, { query: params }) => {
      assert.equal(params.search, expected)
      return page
    } })
    await service.listVillages({ query })
  })
}

test('Home handoff and all Map pages remain public and token-free across login and logout', async t => {
  const calls = [], rows = [dto, { ...dto, id: 43, latitude: null, longitude: null }, { ...dto, id: 44, latitude: 0, longitude: 0 }]
  const client = createApiClient({ fetchImpl: async (url, init) => {
    calls.push({ url, init })
    if (url.endsWith('/login')) return json({ accessToken: 'simulated-token', tokenType: 'Bearer', expiresIn: 600 })
    if (url.endsWith('/auth/me')) {
      assert.equal(init.headers.get('Authorization'), 'Bearer simulated-token')
      return json({ username: 'synthetic', roles: ['ADMIN'] })
    }
    const parsed = new URL(url, 'https://frontend.example.test')
    assert.equal(parsed.pathname, '/api/v1/public/villages')
    assert.equal(init.headers.has('Authorization'), false)
    assert.equal(init.credentials, 'omit')
    assert.equal(init.method, 'GET')
    assert.equal(parsed.searchParams.get('sortBy'), 'id')
    assert.equal(parsed.searchParams.get('sortDir'), 'asc')
    for (const key of parsed.searchParams.keys()) assert.ok(['page', 'size', 'search', 'sortBy', 'sortDir'].includes(key))
    const number = Number(parsed.searchParams.get('page')), size = Number(parsed.searchParams.get('size'))
    const content = rows.slice(number * size, (number + 1) * size), totalPages = Math.ceil(rows.length / size)
    return json({ content, number, size, totalElements: rows.length, totalPages, numberOfElements: content.length,
      first: number === 0, last: number + 1 >= totalPages, hasNext: number + 1 < totalPages, hasPrevious: number > 0, empty: !content.length })
  } })
  const session = createAuthSession({ service: createAuthService({ request: client }) })
  t.after(() => session.dispose())
  const home = createVillageHomeService({ mode: 'api', request: client })
  const map = createVillageMapService({ mode: 'api', request: client, pageSize: 2 })
  assert.equal((await home.getFeatured()).status, 'unavailable')
  assert.equal(calls.length, 0)
  assert.equal((await map.listVillages()).total, 3)
  await session.login({ username: 'synthetic', password: 'simulated-password' })
  const before = calls.length
  assert.equal((await home.getFeatured()).status, 'unavailable')
  assert.equal(calls.length, before)
  const target = homeSearchLocation(' بتير & Battir ', { mode: 'api' })
  await createVillageExplorerService({ mode: 'api', request: client }).listVillages(readExplorerQuery(new URLSearchParams(target.search)))
  assert.equal(new URL(calls.at(-1).url, 'https://frontend.example.test').searchParams.get('search'), 'بتير & Battir')
  const data = await map.listVillages()
  assert.deepEqual(data.items.map(item => item.coordinates), [[31, 35], null, [0, 0]])
  session.logout()
  assert.equal((await map.listVillages()).complete, true)
  assert.equal(calls.filter(call => call.url.includes('/public/')).length, 7)
})
