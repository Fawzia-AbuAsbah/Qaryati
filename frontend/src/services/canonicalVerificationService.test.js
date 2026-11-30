import assert from 'node:assert/strict'
import test from 'node:test'
import { createCanonicalVerificationService } from './canonicalVerificationService.js'
import { fixture, admin, review, token } from './canonicalVerificationTestSupport.js'

test('ADMIN service calls only exact Village review/verify routes and sends the review token', async () => {
  const data = fixture(), value = await data.service.review('village', '7')
  assert.equal(data.calls[0].path, '/villages/7/review')
  await data.service.mutate('village', '7', 'verify', value)
  assert.equal(data.calls[1].path, '/villages/7/verify')
  assert.equal(data.calls[1].init.method, 'POST'); assert.deepEqual(data.calls[1].init.body, { reviewToken: token })
})

test('Population reopen uses the exact protected route and preserves a supplied reason', async () => {
  const data = fixture(); data.handle(path => path.endsWith('/review') ? review('population', 'VERIFIED', 9) : review('population', 'DRAFT', 9))
  const value = await data.service.review('population', '9')
  await data.service.mutate('population', '9', 'reopen', value, 'Correct source')
  assert.equal(data.calls[1].path, '/population-records/9/reopen')
  assert.deepEqual(data.calls[1].init.body, { reviewToken: token, reason: 'Correct source' })
})

for (const roles of [[], ['VIEWER'], ['EDITOR']]) test(`non-admin roles cannot issue canonical requests: ${roles.join('/') || 'none'}`, async () => {
  const session = { ...admin(), user: { username: 'member', roles, rolesVerified: true } }
  let calls = 0
  const service = createCanonicalVerificationService({ mode: 'api', getSession: () => session, request: async () => { calls++ } })
  await assert.rejects(service.review('village', '7'), { code: 'forbidden' })
  assert.equal(calls, 0)
})

test('Mock Mode cannot simulate an ADMIN review and 409 is propagated for explicit refresh', async () => {
  const mock = fixture({ mode: 'mock' })
  await assert.rejects(mock.service.review('village', '7'), { code: 'UNAVAILABLE' }); assert.equal(mock.calls.length, 0)
  const data = fixture(); data.handle(() => { throw Object.assign(new Error('stale'), { status: 409 }) })
  await assert.rejects(data.service.review('village', '7'), { status: 409 })
})
