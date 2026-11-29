import { toBackendId, toRouteId } from './villageAdapters.js'
import { sourceLocalDate } from './sourceContracts.js'
import { publicDatePrecisions, publicSiteTypes, publicCultureTypes, publicHeritageRequest } from './publicHeritageAdapters.js'
import { adaptVillagePage } from './paginationAdapters.js'

export const heritageStatuses = Object.freeze(['DRAFT', 'UNDER_REVIEW', 'VERIFIED', 'REJECTED', 'DISPUTED'])
export const heritageStatusLabels = Object.freeze({ DRAFT: 'مسودة', UNDER_REVIEW: 'قيد المراجعة', VERIFIED: 'معتمد', REJECTED: 'مرفوض', DISPUTED: 'متنازع عليه' })
export const heritageModules = Object.freeze({
  overviews: Object.freeze({ route: 'village-historical-overviews', label: 'نبذة تاريخية',
    fields: ['id', 'villageId', 'overview', 'updatedAt', 'verificationStatus', 'sourceIds'] }),
  events: Object.freeze({ route: 'historical-events', label: 'الأحداث التاريخية',
    fields: ['id', 'villageId', 'title', 'description', 'eventDate', 'yearFrom', 'yearTo', 'datePrecision', 'verificationStatus', 'createdAt', 'sourceIds'] }),
  sites: Object.freeze({ route: 'heritage-sites', label: 'المواقع التراثية',
    fields: ['id', 'villageId', 'name', 'siteType', 'description', 'latitude', 'longitude', 'conditionNotes', 'verificationStatus', 'sourceIds'] }),
  culture: Object.freeze({ route: 'cultural-heritage', label: 'التراث الثقافي',
    fields: ['id', 'villageId', 'name', 'heritageType', 'description', 'verificationStatus', 'sourceIds'] }),
})
export function heritageModule(key) {
  if (!Object.hasOwn(heritageModules, key)) throw new TypeError('Unsupported Heritage module')
  return heritageModules[key]
}
export function exactObject(dto, fields) {
  if (!dto || typeof dto !== 'object' || Array.isArray(dto) || Object.keys(dto).length !== fields.length
    || fields.some(key => !Object.hasOwn(dto, key))) throw new TypeError('Invalid protected response shape')
}
function text(value, nullable = false) {
  if (nullable && value === null) return value
  if (typeof value !== 'string') throw new TypeError('Invalid protected text')
  return value // Do not trim/replace legacy editorial content that an ADMIN must inspect.
}
function enumeration(value, values) {
  if (!values.includes(value)) throw new TypeError('Invalid protected enum')
  return value
}
function instant(value) {
  if (value !== null && (typeof value !== 'string' || !/T.*Z$/.test(value) || !Number.isFinite(Date.parse(value))))
    throw new TypeError('Invalid protected timestamp')
}
export function adaptHeritageAdminRecord(dto, module, expected = {}) {
  exactObject(dto, heritageModule(module).fields)
  toRouteId(dto.id); toRouteId(dto.villageId)
  if ((expected.id && dto.id !== toBackendId(expected.id)) || (expected.villageId && dto.villageId !== toBackendId(expected.villageId)))
    throw new TypeError('Mismatched Heritage record identity')
  enumeration(dto.verificationStatus, heritageStatuses)
  if (!Array.isArray(dto.sourceIds) || dto.sourceIds.some(id => !Number.isSafeInteger(id))
    || new Set(dto.sourceIds).size !== dto.sourceIds.length) throw new TypeError('Invalid persisted source IDs')
  // Nonpositive legacy source IDs remain visible for recovery; never use them as request paths.
  switch (module) {
    case 'overviews': text(dto.overview); instant(dto.updatedAt); break
    case 'events':
      text(dto.title); text(dto.description); sourceLocalDate(dto.eventDate)
      for (const year of [dto.yearFrom, dto.yearTo])
        if (year !== null && (!Number.isSafeInteger(year) || year < 1 || year > 2200)) throw new TypeError('Invalid historical year')
      enumeration(dto.datePrecision, publicDatePrecisions); instant(dto.createdAt); break
    case 'sites':
      text(dto.name); text(dto.description, true); text(dto.conditionNotes, true); enumeration(dto.siteType, publicSiteTypes)
      for (const [value, limit] of [[dto.latitude, 90], [dto.longitude, 180]])
        if (value !== null && (typeof value !== 'number' || !Number.isFinite(value) || Math.abs(value) > limit)) throw new TypeError('Invalid protected coordinate')
      break
    case 'culture': text(dto.name); text(dto.description); enumeration(dto.heritageType, publicCultureTypes); break
  }
  return Object.freeze({ ...dto, sourceIds: Object.freeze([...dto.sourceIds]) })
}
export function reviewToken(value) {
  if (typeof value !== 'string' || value.length !== 64 || !/^[0-9a-f]{64}$/.test(value)) throw new TypeError('Invalid review token')
  return value
}
export function adaptHeritageReview(dto, module, expected) {
  exactObject(dto, ['record', 'reviewToken'])
  return Object.freeze({ record: adaptHeritageAdminRecord(dto.record, module, expected), reviewToken: reviewToken(dto.reviewToken) })
}
export function heritageReasonValid(reason) {
  if (typeof reason !== 'string') return false
  // eslint-disable-next-line no-control-regex -- Match backend String.isBlank/@NotBlank, without imposing a length limit.
  return !/^[\u0009-\u000d\u001c-\u0020\u1680\u2000-\u2006\u2008-\u200a\u2028\u2029\u205f\u3000]*$/u.test(reason)
}
export function heritageMutationBody(action, review, reason) {
  const token = reviewToken(review?.reviewToken), status = review?.record?.verificationStatus
  if (action === 'verify' && status === 'DRAFT') return Object.freeze({ reviewToken: token })
  if (action === 'reopen' && heritageStatuses.includes(status) && status !== 'DRAFT') {
    // Backend @NotBlank has no @Size maximum. Preserve the submitted reason verbatim.
    if (!heritageReasonValid(reason)) throw Object.assign(new TypeError('Reopen reason required'), { code: 'HERITAGE_VALIDATION' })
    return Object.freeze({ reviewToken: token, reason })
  }
  throw Object.assign(new TypeError('Unsupported Heritage transition'), { code: 'HERITAGE_VALIDATION' })
}
export function adaptHeritageAdminPage(dto, module, requested) {
  exactObject(dto, ['content', 'page', 'size', 'totalElements', 'totalPages'])
  const { page, size } = publicHeritageRequest(dto)
  if (!Array.isArray(dto.content) || !Number.isSafeInteger(dto.totalElements) || dto.totalElements < 0
    || dto.totalPages !== Math.ceil(dto.totalElements / size) || page !== requested.page || size !== requested.size
    || dto.content.length !== (page < dto.totalPages ? Math.min(size, dto.totalElements - page * size) : 0))
    throw new TypeError('Invalid protected page')
  const items = dto.content.map(row => adaptHeritageAdminRecord(row, module, { villageId: requested.villageId }))
  if (new Set(items.map(row => row.id)).size !== items.length) throw new TypeError('Duplicate Heritage records')
  if (module === 'culture' && items.some(row => (requested.heritageType && row.heritageType !== requested.heritageType)
    || (requested.verificationStatus && row.verificationStatus !== requested.verificationStatus))) throw new TypeError('Mismatched cultural filter')
  return Object.freeze({ page, size, totalElements: dto.totalElements, totalPages: dto.totalPages, items: Object.freeze(items) })
}
export function adaptHeritageVillages(dto, requested) {
  const page = adaptVillagePage(dto)
  if (dto.number !== requested.page || dto.size !== requested.size) throw new TypeError('Mismatched village page')
  return page
}
export function heritageAdminError(error, mutation = false) {
  if (error?.code === 'HERITAGE_VALIDATION') return 'تحقق من الإجراء المطلوب وأدخل سبب إعادة فتح غير فارغ.'
  if (error?.status === 401 || error?.code === 'AUTH_REQUIRED') return 'انتهت الجلسة. سجّل الدخول مجددًا.'
  if (error?.status === 403) return 'لا تتوفر صلاحية المدير. حدّث صلاحيات الحساب.'
  if (error?.status === 400) return 'لم يُقبل الطلب. تحقق من البيانات ثم راجع السجل مجددًا.'
  if (error?.status === 404) return 'السجل أو المرجع المطلوب غير موجود.'
  if (error?.status === 409) return 'تعارض في المحتوى أو الحالة أو شروط الاعتماد. راجع السجل مجددًا قبل أي إجراء.'
  if (mutation) return 'تعذّر تأكيد نتيجة العملية؛ قد تكون قد اكتملت. أعد مراجعة السجل بطلب جديد قبل أي إجراء آخر.'
  return 'تعذّر تحميل البيانات. أعد المحاولة.'
}
