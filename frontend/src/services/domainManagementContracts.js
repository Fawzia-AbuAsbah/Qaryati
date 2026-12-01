import { toBackendId, toRouteId } from './villageAdapters.js'

export const domainModules = Object.freeze({
  products: Object.freeze({ label: 'المنتجات الزراعية', route: '/agricultural-products', fields: ['nameAr', 'nameEn', 'productType'], types: ['CROP', 'LIVESTOCK', 'PROCESSED_PRODUCT', 'OTHER'] }),
  villageAgriculture: Object.freeze({ label: 'زراعة القرى', route: '/village-agriculture', fields: ['villageId', 'productId', 'description', 'importance'], types: ['LOW', 'MEDIUM', 'HIGH'], requiredVillageFilter: true }),
  activities: Object.freeze({ label: 'الأنشطة الاقتصادية', route: '/economic-activities', fields: ['villageId', 'name', 'activityType', 'description'], types: ['AGRICULTURE', 'CRAFT', 'INDUSTRY', 'TRADE', 'TOURISM', 'OTHER'] }),
  facilities: Object.freeze({ label: 'المرافق المجتمعية', route: '/community-facilities', fields: ['villageId', 'name', 'facilityType', 'description', 'latitude', 'longitude'], types: ['SCHOOL', 'CLINIC', 'LIBRARY', 'COMMUNITY_CENTER', 'PARK', 'SPORTS', 'OTHER'] }),
})

export function domainModule(value) { if (!Object.hasOwn(domainModules, value)) throw new TypeError('Unsupported management module'); return domainModules[value] }
function exact(dto, fields) { if (!dto || typeof dto !== 'object' || Array.isArray(dto) || Object.keys(dto).length !== fields.length || fields.some(k => !Object.hasOwn(dto, k))) throw new TypeError('Invalid protected response') }
function id(value, field) { try { return toRouteId(value) } catch { throw new TypeError(`Invalid ${field}`) } }
function nullableText(value, field) { if (value !== null && typeof value !== 'string') throw new TypeError(`Invalid ${field}`); return value }
function enumValue(value, values, field) { if (!values.includes(value)) throw new TypeError(`Invalid ${field}`); return value }
function coordinate(value, bound, field) { if (value === null) return null; if (typeof value !== 'number' || !Number.isFinite(value) || Math.abs(value) > bound) throw new TypeError(`Invalid ${field}`); return value }

export function adaptDomainRecord(module, dto, expectedId) {
  const config = domainModule(module), fields = ['id', ...config.fields]; exact(dto, fields)
  const recordId = id(dto.id, 'record ID'); if (expectedId !== undefined && recordId !== id(expectedId, 'record ID')) throw new TypeError('Mismatched record identity')
  const base = { id: recordId, backendId: Number(recordId) }
  if (module === 'products') return Object.freeze({ ...base, nameAr: nullableText(dto.nameAr, 'Arabic name'), nameEn: nullableText(dto.nameEn, 'English name'), productType: enumValue(dto.productType, config.types, 'product type') })
  if (module === 'villageAgriculture') return Object.freeze({ ...base, villageId: id(dto.villageId, 'village ID'), productId: id(dto.productId, 'product ID'), description: nullableText(dto.description, 'description'), importance: dto.importance === null ? null : enumValue(dto.importance, config.types, 'importance') })
  if (module === 'activities') return Object.freeze({ ...base, villageId: id(dto.villageId, 'village ID'), name: nullableText(dto.name, 'name'), activityType: enumValue(dto.activityType, config.types, 'activity type'), description: nullableText(dto.description, 'description') })
  const latitude = coordinate(dto.latitude, 90, 'latitude'), longitude = coordinate(dto.longitude, 180, 'longitude')
  if ((latitude === null) !== (longitude === null)) throw new TypeError('Coordinates must be paired')
  return Object.freeze({ ...base, villageId: id(dto.villageId, 'village ID'), name: nullableText(dto.name, 'name'), facilityType: enumValue(dto.facilityType, config.types, 'facility type'), description: nullableText(dto.description, 'description'), latitude, longitude })
}

export function adaptDomainList(module, dto, filter) {
  if (!Array.isArray(dto)) throw new TypeError('Expected protected list')
  const records = dto.map(item => adaptDomainRecord(module, item)); if (new Set(records.map(item => item.id)).size !== records.length) throw new TypeError('Duplicate records')
  if (filter && records.some(item => item.villageId !== String(filter))) throw new TypeError('Mismatched village filter')
  return Object.freeze(records)
}

function positive(value, field) { try { return toBackendId(String(value)) } catch { throw Object.assign(new TypeError(`Invalid ${field}`), { code: 'VALIDATION' }) } }
function text(value, field, required, max) { if (typeof value !== 'string' || (required && !value.trim()) || (max && value.length > max)) throw Object.assign(new TypeError(`Invalid ${field}`), { code: 'VALIDATION' }); return value }
function optional(value, field) { if (value !== null && typeof value !== 'string') throw Object.assign(new TypeError(`Invalid ${field}`), { code: 'VALIDATION' }); return value }
function option(value, allowed, field, nullable = false) { if (nullable && (value === null || value === '')) return null; if (!allowed.includes(value)) throw Object.assign(new TypeError(`Invalid ${field}`), { code: 'VALIDATION' }); return value }
function decimal(value, limit, field) { if (value === '' || value === null) return null; if (typeof value !== 'number' || !Number.isFinite(value) || Math.abs(value) > limit || !/^[-+]?\d{1,3}(?:\.\d{1,6})?$/.test(String(value))) throw Object.assign(new TypeError(`Invalid ${field}`), { code: 'VALIDATION' }); return value }

export function domainRequestBody(module, draft) {
  const config = domainModule(module)
  if (!draft || typeof draft !== 'object') throw Object.assign(new TypeError('Invalid request'), { code: 'VALIDATION' })
  if (module === 'products') return Object.freeze({ nameAr: text(draft.nameAr, 'nameAr', true, 160), nameEn: optional(draft.nameEn, 'nameEn'), productType: option(draft.productType, config.types, 'productType') })
  if (module === 'villageAgriculture') return Object.freeze({ villageId: positive(draft.villageId, 'villageId'), productId: positive(draft.productId, 'productId'), description: optional(draft.description, 'description'), importance: option(draft.importance, config.types, 'importance', true) })
  if (module === 'activities') return Object.freeze({ villageId: positive(draft.villageId, 'villageId'), name: text(draft.name, 'name', true, 200), activityType: option(draft.activityType, config.types, 'activityType'), description: optional(draft.description, 'description') })
  const latitude = decimal(draft.latitude, 90, 'latitude'), longitude = decimal(draft.longitude, 180, 'longitude')
  if ((latitude === null) !== (longitude === null)) throw Object.assign(new TypeError('Coordinates must be paired'), { code: 'VALIDATION' })
  return Object.freeze({ villageId: positive(draft.villageId, 'villageId'), name: text(draft.name, 'name', true, 200), facilityType: option(draft.facilityType, config.types, 'facilityType'), description: optional(draft.description, 'description'), latitude, longitude })
}

export function emptyDomainDraft(module) { return Object.freeze(Object.fromEntries(domainModule(module).fields.map(field => [field, field === 'description' || field === 'nameEn' ? null : '']))) }
export function recordDraft(module, record) { const draft = {}; domainModule(module).fields.forEach(field => { draft[field] = record[field] ?? null }); return draft }
export function domainError(error) { if (error?.code === 'AUTH_REQUIRED' || error?.status === 401) return 'انتهت الجلسة. سجّل الدخول مجددًا.'; if (error?.code === 'FORBIDDEN' || error?.status === 403) return 'لا تتوفر الصلاحية المطلوبة.'; if (error?.code === 'UNAVAILABLE') return 'تتطلب هذه الشاشة وضع API؛ لا تُحاكي عمليات التحرير في وضع العرض التجريبي.'; if (error?.code === 'VALIDATION' || error?.status === 400) return 'تحقق من الحقول المطلوبة والقيم الرقمية.'; if (error?.status === 404) return 'السجل المطلوب غير موجود.'; if (error?.status === 409) return 'تعذر حفظ التغيير بسبب تعارض أو قيد بيانات.'; return 'تعذر إكمال الطلب. أعد المحاولة.' }
