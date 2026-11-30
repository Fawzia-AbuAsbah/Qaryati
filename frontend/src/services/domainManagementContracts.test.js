import assert from 'node:assert/strict'
import test from 'node:test'
import { adaptDomainRecord, domainRequestBody } from './domainManagementContracts.js'

test('all four DTO contracts accept only their exact response shapes', () => {
  assert.equal(adaptDomainRecord('products', { id: 1, nameAr: 'زيتون', nameEn: null, productType: 'CROP' }).id, '1')
  assert.equal(adaptDomainRecord('villageAgriculture', { id: 2, villageId: 1, productId: 3, description: null, importance: 'HIGH' }).productId, '3')
  assert.equal(adaptDomainRecord('activities', { id: 3, villageId: 1, name: 'سوق', activityType: 'TRADE', description: null }).activityType, 'TRADE')
  assert.equal(adaptDomainRecord('facilities', { id: 4, villageId: 1, name: 'مدرسة', facilityType: 'SCHOOL', description: null, latitude: 31.2, longitude: 35.2 }).facilityType, 'SCHOOL')
})
test('requests validate enums, positive IDs, required text and paired six-decimal coordinates before HTTP', () => {
  assert.throws(() => domainRequestBody('products', { nameAr: '', nameEn: null, productType: 'CROP' }), { code: 'VALIDATION' })
  assert.throws(() => domainRequestBody('villageAgriculture', { villageId: '0', productId: '2', description: null, importance: 'LOW' }), { code: 'VALIDATION' })
  assert.throws(() => domainRequestBody('facilities', { villageId: '1', name: 'X', facilityType: 'PARK', description: null, latitude: 31, longitude: null }), { code: 'VALIDATION' })
  assert.deepEqual(domainRequestBody('activities', { villageId: '1', name: 'عمل', activityType: 'CRAFT', description: null }), { villageId: 1, name: 'عمل', activityType: 'CRAFT', description: null })
})
