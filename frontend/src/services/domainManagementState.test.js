import assert from 'node:assert/strict'
import test from 'node:test'
import { createDomainManagementState } from './domainManagementState.js'

function deferred() { let resolve; const promise = new Promise(done => { resolve = done }); return { promise, resolve } }
const record = Object.freeze({ id: '1', backendId: 1, nameAr: 'زيتون', nameEn: null, productType: 'CROP' })
function service(overrides = {}) { return { isCurrent: () => true, permissions: () => ({ read: true, write: true, remove: true }), subscribeAccess: () => () => {}, list: async () => [record], detail: async () => record, create: async () => record, update: async () => record, remove: async () => {}, ...overrides } }
test('newer list result wins and stale cancelled reads cannot overwrite it', async () => {
  const old = deferred(), next = deferred(); let calls = 0; const store = createDomainManagementState(service({ list: () => (++calls === 1 ? old.promise : next.promise) })); store.start(); const first = store.load(); await Promise.resolve(); const second = store.load(); next.resolve([record]); await second.done; old.resolve([]); await first.done; assert.deepEqual(store.getSnapshot().records, [record]); store.dispose()
})
test('successful mutation refreshes the list and deletion clears the selected record', async () => {
  let reads = 0; const store = createDomainManagementState(service({ list: async () => { reads++; return [record] } })); store.start(); await store.load().done; await store.select('1').done; await store.mutate('remove').done; assert.equal(store.getSnapshot().success, 'remove'); assert.equal(store.getSnapshot().selected, null); assert.ok(reads >= 2); store.dispose()
})
