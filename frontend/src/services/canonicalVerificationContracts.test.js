import assert from 'node:assert/strict'
import test from 'node:test'
import { adaptCanonicalReview, canonicalAction, canonicalMutationBody, canonicalRecordId, canonicalVerificationError } from './canonicalVerificationContracts.js'
import { review, token } from './canonicalVerificationTestSupport.js'

for (const target of ['village', 'population']) {
  test(`${target} review accepts only the actual response envelope and never exposes its token in record data`, () => {
    const value = adaptCanonicalReview(review(target), target)
    assert.equal(value.reviewToken, token); assert.equal(value.record.id, target === 'village' ? '7' : '9')
    assert.equal(Object.hasOwn(value.record, 'reviewToken'), false)
  })
}

test('canonical transition body is token-only for verify and requires a nonblank reopen reason', () => {
  const draft = adaptCanonicalReview(review('village'), 'village')
  assert.deepEqual(canonicalMutationBody('verify', draft), { reviewToken: token })
  const verified = adaptCanonicalReview(review('population', 'VERIFIED'), 'population')
  assert.throws(() => canonicalMutationBody('reopen', verified, '   '), TypeError)
  assert.deepEqual(canonicalMutationBody('reopen', verified, 'Needs correction'), { reviewToken: token, reason: 'Needs correction' })
  assert.throws(() => canonicalMutationBody('verify', verified), TypeError)
})

test('invalid IDs, malformed tokens, status and envelopes fail closed', () => {
  assert.throws(() => canonicalRecordId('0'), TypeError)
  assert.throws(() => adaptCanonicalReview({ ...review('village'), reviewToken: 'invalid' }, 'village'), TypeError)
  assert.throws(() => adaptCanonicalReview({ record: review('population').record, reviewToken: token, extra: true }, 'population'), TypeError)
  assert.equal(canonicalAction(adaptCanonicalReview(review('population', 'DRAFT'), 'population')), 'verify')
  assert.equal(canonicalVerificationError({ status: 409 }).includes('رمز المراجعة'), true)
})
