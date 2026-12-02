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

function populatedVillageReview() {
  return { ...review('village'),
    names: [{ id: 31, villageId: 7, name: 'اسم سابق', languageCode: 'ar', nameType: 'FORMER', notes: null }],
    relations: [{ id: 41, villageId: 7, relatedVillageId: 8, relatedPlaceName: null, relationType: 'NEARBY', distanceKm: 0 }],
    sources: [{ sourceId: 51, claimNote: 'المجلد الأول\nصفحة 12' }],
  }
}

test('Village review preserves complete nested DTOs as independent immutable snapshot records', () => {
  const dto = populatedVillageReview(), adapted = adaptCanonicalReview(dto, 'village', 7)
  for (const field of ['names', 'relations', 'sources']) {
    assert.deepEqual(adapted[field], dto[field])
    assert.notEqual(adapted[field], dto[field])
    assert.notEqual(adapted[field][0], dto[field][0])
    assert.equal(Object.isFrozen(adapted[field]), true)
    assert.equal(Object.isFrozen(adapted[field][0]), true)
  }
  dto.names[0].notes = 'Changed after review'
  dto.relations[0].distanceKm = 12
  dto.sources[0].claimNote = 'Changed after review'
  assert.equal(adapted.names[0].notes, null)
  assert.equal(adapted.relations[0].distanceKm, 0)
  assert.equal(adapted.sources[0].claimNote, 'المجلد الأول\nصفحة 12')
  assert.deepEqual(canonicalMutationBody('verify', adapted), { reviewToken: token })
})

for (const [field, values] of [
  ['elevationM', [null, 0, -9999999.99, 10000.01, 9999999.99]],
  ['areaKm2', [null, 0.001, 10000000.001, 999999999.999]],
]) {
  test(`review ${field} accepts backend decimal boundaries beyond the old frontend cap`, () => {
    for (const value of values) {
      const dto = review('village'); dto.village[field] = value
      assert.equal(adaptCanonicalReview(dto, 'village').record[field], value)
    }
  })
  test(`review ${field} rejects malformed numbers rather than hiding them as unavailable`, () => {
    for (const value of [undefined, NaN, Infinity, -Infinity, '123', {}, []]) {
      const dto = review('village'); dto.village[field] = value
      assert.throws(() => adaptCanonicalReview(dto, 'village'), TypeError)
    }
  })
}

test('Village review retains null, empty, zero and legacy reference values without imposing verification readiness', () => {
  const dto = populatedVillageReview()
  dto.village.nameOrigin = ''; dto.village.elevationM = 0
  dto.names[0].notes = ''; dto.names[0].name = ''; dto.names[0].languageCode = ''
  dto.relations.push({ id: 42, villageId: 7, relatedVillageId: null, relatedPlaceName: '', relationType: 'OTHER', distanceKm: null })
  dto.sources = [{ sourceId: -2, claimNote: null }, { sourceId: 0, claimNote: '' }]
  const result = adaptCanonicalReview(dto, 'village')
  assert.equal(result.record.nameOrigin, ''); assert.equal(result.record.elevationM, 0)
  assert.deepEqual(result.names, dto.names)
  assert.deepEqual(result.relations, dto.relations)
  assert.deepEqual(result.sources, dto.sources)
})

test('Village review rejects missing or malformed collections before they can be confirmed', () => {
  for (const field of ['names', 'relations', 'sources']) {
    for (const value of [undefined, null, {}, 'invalid', [null]]) {
      const dto = populatedVillageReview(); dto[field] = value
      assert.throws(() => adaptCanonicalReview(dto, 'village'), TypeError)
    }
    const dto = populatedVillageReview(); delete dto[field]
    assert.throws(() => adaptCanonicalReview(dto, 'village'), TypeError)
  }
})

test('nested review fields require safe types and matching Village membership', () => {
  const mutations = [
    dto => { delete dto.names[0].notes },
    dto => { dto.names[0].villageId = 8 },
    dto => { dto.names[0].id = Number.MAX_SAFE_INTEGER + 1 },
    dto => { dto.names[0].name = { text: 'Hidden content' } },
    dto => { dto.names[0].nameType = 'UNKNOWN' },
    dto => { dto.relations[0].villageId = 8 },
    dto => { dto.relations[0].relatedVillageId = '8' },
    dto => { dto.relations[0].relatedPlaceName = {} },
    dto => { dto.relations[0].relationType = 'UNKNOWN' },
    dto => { dto.relations[0].distanceKm = Infinity },
    dto => { dto.sources[0].sourceId = Number.MAX_SAFE_INTEGER + 1 },
    dto => { dto.sources[0].claimNote = [] },
    dto => { dto.sources[0].title = 'Not part of this review DTO' },
  ]
  for (const mutate of mutations) {
    const dto = populatedVillageReview(); mutate(dto)
    assert.throws(() => adaptCanonicalReview(dto, 'village'), TypeError)
  }
})

test('existing geographic range and paired-coordinate validation remain enforced', () => {
  for (const coordinates of [[91, 0], [0, -181], [null, 0], [0, null]]) {
    const dto = review('village'); [dto.village.latitude, dto.village.longitude] = coordinates
    assert.throws(() => adaptCanonicalReview(dto, 'village'), TypeError)
  }
})
