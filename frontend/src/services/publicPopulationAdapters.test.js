import assert from 'node:assert/strict'
import test from 'node:test'
import { adaptPublicPopulationPage, adaptPublicPopulationRecord, publicPopulationRequest } from './publicPopulationAdapters.js'

const record = Object.freeze({ referenceYear: 2022, referenceDate: '2022-06-01', populationCount: 1250 })
const page = Object.freeze({ content: [record], page: 0, size: 20, totalElements: 1, totalPages: 1 })

test('public population contracts retain exactly the approved three fields', () => {
  assert.deepEqual(adaptPublicPopulationRecord(record), record)
  assert.deepEqual(adaptPublicPopulationPage(page, { page: 0, size: 20 }), {
    page: 0, size: 20, totalElements: 1, totalPages: 1, items: [record], empty: false,
  })
})

for (const expanded of ['id', 'sourceId', 'notes', 'methodology', 'verificationStatus', 'createdAt']) {
  test(`public population rejects protected field ${expanded}`, () => {
    assert.throws(() => adaptPublicPopulationRecord({ ...record, [expanded]: null }), TypeError)
  })
}

test('public population validates pagination, dates and safe bounded requests', () => {
  for (const input of [{ page: -1 }, { size: 0 }, { size: 101 }, { page: 1.5 }]) {
    assert.throws(() => publicPopulationRequest(input), TypeError)
  }
  assert.throws(() => adaptPublicPopulationRecord({ ...record, referenceDate: '2021-01-01' }), TypeError)
  assert.throws(() => adaptPublicPopulationPage({ ...page, totalPages: 2 }, { page: 0, size: 20 }), TypeError)
})
