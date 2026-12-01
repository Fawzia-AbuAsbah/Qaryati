import assert from 'node:assert/strict'
import test from 'node:test'
import { adaptHeritageAdminRecord, adaptHeritageReview, adaptHeritageAdminPage, heritageMutationBody,
  reviewToken, heritageStatuses, heritageAdminError } from './heritageAdminContracts.js'
import { record, envelope, modules, token, page } from './heritageAdminTestSupport.js'

for (const module of modules) {
  test(`${module}: exact protected fields, identity and displayed text survive review unchanged`, () => {
    const dto = envelope(module)
    const result = adaptHeritageReview(dto, module, { id: '3', villageId: '42' })
    assert.deepEqual(result, dto); assert.ok(Object.isFrozen(result.record)); assert.ok(Object.isFrozen(result.record.sourceIds))
    for (const field of Object.keys(dto.record)) {
      const incomplete = { ...dto.record }; delete incomplete[field]
      assert.throws(() => adaptHeritageAdminRecord(incomplete, module), TypeError)
    }
    assert.throws(() => adaptHeritageReview({ ...dto, extra: null }, module), TypeError)
    assert.throws(() => adaptHeritageReview({ ...dto, record: { ...dto.record, reviewToken: token } }, module), TypeError)
    for (const expected of [{ id: '4' }, { villageId: '43' }]) assert.throws(() => adaptHeritageReview(dto, module, expected), TypeError)
    for (const other of modules.filter(key => key !== module)) assert.throws(() => adaptHeritageReview(dto, other), TypeError)
  })
  test(`${module}: all supported states remain reviewable including legacy content/source repair`, () => {
    for (const status of heritageStatuses) assert.equal(adaptHeritageAdminRecord(record(module, status), module).verificationStatus, status)
    const legacy = { ...record(module, 'DISPUTED'), sourceIds: [-2, 0, 12] }
    assert.deepEqual(adaptHeritageAdminRecord(legacy, module).sourceIds, [-2, 0, 12])
    for (const sourceIds of [null, [null], [1.5], [12, 12]]) assert.throws(() => adaptHeritageAdminRecord({ ...legacy, sourceIds }, module), TypeError)
    for (const verificationStatus of [null, 'UNKNOWN', 'draft']) assert.throws(() => adaptHeritageAdminRecord({ ...legacy, verificationStatus }, module), TypeError)
    assert.throws(() => adaptHeritageAdminRecord({ ...legacy, id: 0 }, module), TypeError)
  })
  test(`${module}: list page metadata and village association are validated before selection`, () => {
    const result = adaptHeritageAdminPage(page(module), module, { page: 0, size: 20, villageId: '42' })
    assert.equal(result.items[0].id, 3)
    for (const patch of [{ totalPages: 9 }, { content: [] }, { size: 101 }, { page: 1 }, { content: [record(module, 'DRAFT', 3, 43)] },
      { content: [record(module), record(module)], totalElements: 2 }])
      assert.throws(() => adaptHeritageAdminPage({ ...page(module), ...patch }, module, { page: 0, size: 20, villageId: '42' }), TypeError)
    assert.deepEqual(adaptHeritageAdminPage({ ...page(module), page: 4, content: [] }, module,
      { page: 4, size: 20, villageId: '42' }).items, [])
  })
}
test('tokens are exactly 64 lowercase hexadecimal characters, including rejection of trailing line terminators', () => {
  assert.equal(reviewToken(token), token)
  for (const value of [null, undefined, '', 'a'.repeat(63), 'a'.repeat(65), 'A'.repeat(64), 'g'.repeat(64), token + '\n', token + '\r\n'])
    assert.throws(() => reviewToken(value), TypeError)
})
test('mutation bodies contain only the displayed token and verbatim nonblank reason without an invented maximum', () => {
  assert.deepEqual(heritageMutationBody('verify', envelope('events')), { reviewToken: token })
  for (const state of ['VERIFIED', 'UNDER_REVIEW', 'REJECTED', 'DISPUTED']) {
    const reason = '  سبب\n' + 'x'.repeat(10000)
    assert.deepEqual(heritageMutationBody('reopen', envelope('events', state), reason), { reviewToken: token, reason })
    assert.throws(() => heritageMutationBody('verify', envelope('events', state)), TypeError)
  }
  for (const reason of [null, undefined, '', ' \n\t', '\u001c\u3000', 3]) assert.throws(() => heritageMutationBody('reopen', envelope('events', 'VERIFIED'), reason), TypeError)
  assert.equal(heritageMutationBody('reopen', envelope('events', 'VERIFIED'), '\u00a0').reason, '\u00a0')
  assert.throws(() => heritageMutationBody('reopen', envelope('events'), 'سبب'), TypeError)
  assert.throws(() => heritageMutationBody('delete', envelope('events')), TypeError)
})
test('nullable fields and historical dates are kept without publication-only restrictions on recovery', () => {
  const event = { ...record('events'), eventDate: '-0001-01-01', yearFrom: null, datePrecision: 'EXACT', description: '' }
  assert.deepEqual(adaptHeritageAdminRecord(event, 'events'), event)
  const site = { ...record('sites'), latitude: null, longitude: null, conditionNotes: null }
  assert.deepEqual(adaptHeritageAdminRecord(site, 'sites'), site)
  const legacyCulture = { ...record('culture'), description: '' }
  assert.deepEqual(adaptHeritageAdminRecord(legacyCulture, 'culture'), legacyCulture)
  assert.throws(() => adaptHeritageAdminRecord({ ...site, latitude: '31' }, 'sites'), TypeError)
  assert.throws(() => adaptHeritageAdminRecord({ ...event, description: null }, 'events'), TypeError)
  assert.throws(() => adaptHeritageAdminRecord({ ...event, datePrecision: 'APPROXIMATE' }, 'events'), TypeError)
})
test('409 messages do not assume a stale token; uncertain results and validation have different safe guidance', () => {
  assert.match(heritageAdminError({ status: 409 }, true), /المحتوى أو الحالة أو شروط الاعتماد/)
  assert.match(heritageAdminError({ kind: 'network', message: 'SECRET' }, true), /قد تكون قد اكتملت/)
  assert.equal(heritageAdminError({ status: 500, message: 'SECRET' }, true).includes('SECRET'), false)
  assert.match(heritageAdminError({ status: 400 }), /تحقق/)
  assert.match(heritageAdminError({ status: 401 }), /سجّل الدخول/)
  assert.match(heritageAdminError({ status: 403 }), /صلاحية المدير/)
  assert.match(heritageAdminError({ status: 404 }), /غير موجود/)
})
