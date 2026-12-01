import assert from 'node:assert/strict'
import test from 'node:test'
import { createCanonicalVerificationState } from './canonicalVerificationState.js'
import { fixture, deferred, flush, review } from './canonicalVerificationTestSupport.js'

async function ready(target = 'village', id = '7', status = 'DRAFT') {
  const data = fixture(); let current = status
  data.handle(path => {
    if (path.endsWith('/verify')) current = 'VERIFIED'
    if (path.endsWith('/reopen')) current = 'DRAFT'
    return review(target, current, Number(id))
  })
  const store = createCanonicalVerificationState(data.service); store.start(); await store.select(target, id).done; await flush()
  return { ...data, store }
}

test('a successful verification refreshes the protected review and requires a new confirmation', async () => {
  const { store, calls } = await ready(); store.confirm(true)
  await store.submit('verify').done; await flush()
  assert.equal(store.getSnapshot().record.status, 'VERIFIED')
  assert.equal(store.getSnapshot().success, 'verify')
  assert.equal(store.getSnapshot().confirmed, false)
  assert.equal(calls.filter(call => call.path.endsWith('/review')).length, 2)
  assert.equal(calls.filter(call => call.path.endsWith('/verify')).length, 1)
})

test('a review-token conflict invalidates the action and cannot send another POST without a new review', async () => {
  const { store, handle, calls } = await ready(); handle(() => { throw Object.assign(new Error('stale'), { status: 409 }) })
  store.confirm(true); await store.submit('verify').done
  assert.equal(store.getSnapshot().reviewStatus, 'required'); assert.equal(store.submit('verify'), null)
  assert.equal(calls.filter(call => call.path.endsWith('/verify')).length, 1)
})

test('changing selection cancels a stale review and suppresses its late result', async () => {
  const data = fixture(), pending = deferred(); let signal
  data.handle((_path, init) => { signal = init.signal; return pending.promise })
  const store = createCanonicalVerificationState(data.service); store.start(); const old = store.select('village', '7'); await flush()
  store.select('population', '9'); assert.equal(signal.aborted, true)
  pending.resolve(review('village')); await old.done; await flush()
  assert.equal(store.getSnapshot().target, 'population'); assert.equal(store.getSnapshot().record, null)
  store.dispose()
})
