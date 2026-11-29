import assert from 'node:assert/strict'
import test from 'node:test'
import { adaptPublicHistoricalOverview, adaptPublicHistoricalEvent, adaptPublicHeritageSite, adaptPublicCulturalHeritage,
  adaptPublicHeritagePage, publicHeritageRequest, publicDatePrecisions, publicSiteTypes, publicCultureTypes } from './publicHeritageAdapters.js'
import { formatPublicHistoricalDate, publicSiteLabels, publicCultureLabels } from './publicHeritagePresentation.js'

const event = { title: 'حدث', description: 'وصف', eventDate: null, yearFrom: null, yearTo: null, datePrecision: 'UNKNOWN' }
const site = { name: 'عين', siteType: 'SPRING', description: null }
const culture = { name: 'تطريز', heritageType: 'CRAFT', description: 'حرفة تقليدية' }
const records = { historicalOverview: [{ overview: 'نبذة' }, adaptPublicHistoricalOverview],
  historicalEvents: [event, adaptPublicHistoricalEvent], heritageSites: [site, adaptPublicHeritageSite],
  culturalHeritage: [culture, adaptPublicCulturalHeritage] }
const envelope = (record = event, extra = {}) => ({ content: [record], page: 0, size: 20, totalElements: 1, totalPages: 1, ...extra })

for (const [section, [dto, adapt]] of Object.entries(records)) {
  test(`${section}: exact public fields are preserved, immutable and have no invented identity`, () => {
    assert.deepEqual(adapt(dto), dto)
    assert.ok(Object.isFrozen(adapt(dto)))
    assert.equal(Object.hasOwn(adapt(dto), 'id'), false)
  })
  test(`${section}: missing, extra, nonobject and protected fields are rejected`, () => {
    for (const field of ['id', 'villageId', 'sourceId', 'sourceIds', 'verificationStatus', 'reviewerId', 'audit',
      'reviewToken', 'reviewedContentHash', 'createdAt', 'updatedAt', 'latitude', 'longitude', 'conditionNotes'])
      assert.throws(() => adapt({ ...dto, [field]: null }), TypeError)
    for (const field of Object.keys(dto)) {
      const missing = { ...dto }; delete missing[field]
      assert.throws(() => adapt(missing), TypeError)
      assert.throws(() => adapt({ ...dto, [field]: undefined }), TypeError)
    }
    for (const value of [null, [], 'text', 4]) assert.throws(() => adapt(value), TypeError)
  })
}

test('only approved nullable text fields accept null, preserving null and optional whitespace', () => {
  assert.deepEqual(adaptPublicHistoricalOverview({ overview: null }), { overview: null })
  assert.equal(adaptPublicHeritageSite(site).description, null)
  assert.equal(adaptPublicHeritageSite({ ...site, description: '' }).description, '')
  assert.equal(adaptPublicHeritageSite({ ...site, description: '  ' }).description, '  ')
  assert.equal(adaptPublicHistoricalOverview({ overview: '  النص\n' }).overview, '  النص\n')
  for (const [dto, adapt] of Object.values(records)) for (const key of Object.keys(dto)) {
    if (dto[key] === null) continue
    for (const value of [false, 3, {}, []]) assert.throws(() => adapt({ ...dto, [key]: value }), TypeError)
  }
  for (const [dto, adapt, field] of [[event, adaptPublicHistoricalEvent, 'title'], [event, adaptPublicHistoricalEvent, 'description'],
    [site, adaptPublicHeritageSite, 'name'], [culture, adaptPublicCulturalHeritage, 'name'], [culture, adaptPublicCulturalHeritage, 'description']])
    for (const value of [null, '', '   ']) assert.throws(() => adapt({ ...dto, [field]: value }), TypeError)
  assert.throws(() => adaptPublicHistoricalEvent({ ...event, title: 'x'.repeat(251) }), TypeError)
  assert.throws(() => adaptPublicCulturalHeritage({ ...culture, name: 'x'.repeat(201) }), TypeError)
})

const dates = [
  ['EXACT', { eventDate: '1948-05-01' }, 'التاريخ: 1948-05-01'],
  ['YEAR', { yearFrom: 1 }, 'سنة 1'],
  ['PERIOD', { yearFrom: 1, yearTo: 2200 }, 'من سنة 1 إلى سنة 2200'],
  ['UNKNOWN', {}, 'التاريخ غير معروف'],
]
for (const [datePrecision, values, label] of dates) {
  test(`${datePrecision}: precise dates and Arabic labels preserve historical semantics`, () => {
    const adapted = adaptPublicHistoricalEvent({ ...event, ...values, datePrecision })
    assert.equal(formatPublicHistoricalDate(adapted), label)
    assert.deepEqual(adapted, { ...event, ...values, datePrecision })
  })
}
for (const eventDate of ['0001-01-01', '0000-02-29', '-0001-12-31', '-10000-01-01', '+10000-01-01', '+999999999-12-31']) {
  test(`LocalDate ${eventDate} retains its exact year without JS Date conversion`, () => {
    const adapted = adaptPublicHistoricalEvent({ ...event, datePrecision: 'EXACT', eventDate })
    assert.equal(adapted.eventDate, eventDate)
    assert.equal(formatPublicHistoricalDate(adapted), `التاريخ: ${eventDate}`)
  })
}
for (const invalid of [
  { datePrecision: null }, { datePrecision: 'APPROXIMATE' }, { datePrecision: 'EXACT' },
  { datePrecision: 'YEAR' }, { datePrecision: 'YEAR', yearFrom: 0 }, { datePrecision: 'YEAR', yearFrom: 2201 },
  { datePrecision: 'PERIOD', yearFrom: 1950, yearTo: 1948 }, { yearFrom: 1948 },
  { datePrecision: 'YEAR', yearFrom: 1948, yearTo: 1948 }, { datePrecision: 'PERIOD', yearFrom: '1', yearTo: 2 },
  ...['1900-02-29', '2024-04-31', '1948-00-01', '1948-13-01', '1948-01-00', '1948-1-1',
    '1948-01-01T00:00:00Z', '+1948-01-01', '-0000-01-01', '+010000-01-01', '-00001-01-01']
    .map(eventDate => ({ datePrecision: 'EXACT', eventDate })),
]) test(`invalid date or precision ${JSON.stringify(invalid)} is rejected`, () => {
  assert.throws(() => adaptPublicHistoricalEvent({ ...event, ...invalid }), TypeError)
})

test('enum allowlists and Arabic labels cover exactly the committed production enums', () => {
  assert.deepEqual(publicDatePrecisions, ['EXACT', 'YEAR', 'PERIOD', 'UNKNOWN'])
  assert.deepEqual(Object.keys(publicSiteLabels), publicSiteTypes)
  assert.deepEqual(Object.keys(publicCultureLabels), publicCultureTypes)
  for (const value of publicSiteTypes) {
    assert.equal(adaptPublicHeritageSite({ ...site, siteType: value }).siteType, value)
    assert.match(publicSiteLabels[value], /[\u0600-\u06ff]/)
  }
  for (const value of publicCultureTypes) {
    assert.equal(adaptPublicCulturalHeritage({ ...culture, heritageType: value }).heritageType, value)
    assert.match(publicCultureLabels[value], /[\u0600-\u06ff]/)
  }
  for (const value of [null, 'UNKNOWN', 'spring', '__proto__']) {
    assert.throws(() => adaptPublicHeritageSite({ ...site, siteType: value }), TypeError)
    assert.throws(() => adaptPublicCulturalHeritage({ ...culture, heritageType: value }), TypeError)
  }
})

for (const [section, dto] of [['historicalEvents', event], ['heritageSites', site], ['culturalHeritage', culture]]) {
  test(`${section}: immutable pages preserve records and actual empty/out-of-range totals`, () => {
    const page = adaptPublicHeritagePage(envelope(dto), section, { page: 0, size: 20 })
    assert.deepEqual(page.items, [dto]); assert.equal(page.empty, false)
    assert.ok(Object.isFrozen(page.items)); assert.ok(Object.isFrozen(page))
    for (const totalElements of [0, 21]) {
      const out = adaptPublicHeritagePage(envelope(dto, { content: [], page: 3, totalElements,
        totalPages: Math.ceil(totalElements / 20) }), section, { page: 3, size: 20 })
      assert.deepEqual(out.items, []); assert.equal(out.totalElements, totalElements); assert.equal(out.empty, true)
    }
  })
}
test('collection metadata rejects extra/missing keys, invalid numbers and inconsistent contents', () => {
  for (const extra of [{ content: null }, { page: '0' }, { page: -1 }, { size: 0 }, { size: 101 },
    { totalElements: -1 }, { totalElements: 1.5 }, { totalElements: Number.MAX_SAFE_INTEGER + 1 },
    { totalPages: 2 }, { content: [] }, { content: [event, event] }, { id: 3 },
    { page: 2147483647, size: 2 }, { totalPages: 2147483648 }])
    assert.throws(() => adaptPublicHeritagePage(envelope(event, extra), 'historicalEvents'), TypeError)
  for (const field of Object.keys(envelope())) {
    const missing = envelope(); delete missing[field]
    assert.throws(() => adaptPublicHeritagePage(missing, 'historicalEvents'), TypeError)
  }
  assert.throws(() => adaptPublicHeritagePage(envelope(), 'historicalEvents', { page: 1, size: 20 }), TypeError)
  assert.throws(() => adaptPublicHeritagePage(envelope(), '__proto__'), TypeError)
})
test('request bounds match zero-based public pagination and Java offset limits', () => {
  assert.deepEqual(publicHeritageRequest(), { page: 0, size: 20 })
  for (const size of [1, 100]) assert.equal(publicHeritageRequest({ size }).size, size)
  assert.equal(publicHeritageRequest({ page: 2147483647, size: 1 }).page, 2147483647)
  for (const options of [{ page: -1 }, { size: 0 }, { size: 101 }, { page: 0.5 }, { page: '0' },
    { size: null }, { page: 2147483648 }, { page: 2147483647, size: 2 }, { page: 107374183, size: 20 }])
    assert.throws(() => publicHeritageRequest(options), TypeError)
})
