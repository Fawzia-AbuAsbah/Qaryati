import assert from 'node:assert/strict'
import test from 'node:test'
import { createDomainManagementService } from './domainManagementService.js'

const active = Object.freeze({ status: 'authenticated', expiresAt: Date.now() + 60000, checking: false, rolesStale: false, user: Object.freeze({ username: 'admin', roles: Object.freeze(['ADMIN']), rolesVerified: true }) })
const session = () => active
const product = { id: 1, nameAr: 'زيتون', nameEn: null, productType: 'CROP' }
test('uses exact protected paths, server village filters, and CRUD methods', async () => {
  const calls = []; const service = createDomainManagementService({ mode: 'api', getSession: session, request: async (path, init) => { calls.push({ path, init }); return init.method === 'DELETE' ? null : path.includes('economic') ? [] : product } })
  await service.detail('products', '1'); await service.create('products', { nameAr: 'زيتون', nameEn: null, productType: 'CROP' }); await service.remove('products', '1'); await service.list('activities', '7')
  assert.equal(calls[0].path, '/agricultural-products/1'); assert.equal(calls[1].init.method, 'POST'); assert.equal(calls[2].init.method, 'DELETE'); assert.deepEqual(calls[3].init.query, { villageId: 7 })
})
test('VIEWER and Mock Mode issue no protected mutations or reads', async () => {
  let calls = 0; const viewerState = Object.freeze({ ...active, user: Object.freeze({ username: 'viewer', roles: Object.freeze(['VIEWER']), rolesVerified: true }) }); const viewer = () => viewerState; const service = createDomainManagementService({ mode: 'api', getSession: viewer, request: async () => { calls++ } }); await assert.rejects(service.create('products', { nameAr: 'x', nameEn: null, productType: 'CROP' })); const mock = createDomainManagementService({ mode: 'mock', getSession: session, request: async () => { calls++ } }); await assert.rejects(mock.list('products')); assert.equal(calls, 0)
})
