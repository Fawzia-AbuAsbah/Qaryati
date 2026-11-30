import { toBackendId, toRouteId } from './villageAdapters.js'
import { adaptPopulationRecord } from './populationContracts.js'

export const canonicalTargets = Object.freeze({
  village: Object.freeze({ route: '/villages', label: 'قرية' }),
  population: Object.freeze({ route: '/population-records', label: 'سجل سكاني' }),
})

export const villageReviewStatuses = Object.freeze(['DRAFT', 'UNDER_REVIEW', 'VERIFIED', 'REJECTED'])

function exactObject(value, fields, label) {
  if (!value || typeof value !== 'object' || Array.isArray(value) || Object.keys(value).length !== fields.length
    || fields.some(field => !Object.hasOwn(value, field))) throw new TypeError(`Invalid ${label}`)
}

function nullableId(value, label) {
  if (value === null) return null
  try { return toRouteId(value) } catch { throw new TypeError(`Invalid ${label}`) }
}

function nullableText(value, label) {
  if (value !== null && typeof value !== 'string') throw new TypeError(`Invalid ${label}`)
  return value
}

function nullableNumber(value, label, limit) {
  if (value === null) return null
  if (typeof value !== 'number' || !Number.isFinite(value) || Math.abs(value) > limit) throw new TypeError(`Invalid ${label}`)
  return value
}

function instant(value, label) {
  if (value !== null && (typeof value !== 'string' || !Number.isFinite(Date.parse(value)))) throw new TypeError(`Invalid ${label}`)
  return value
}

export function canonicalTarget(value) {
  if (!Object.hasOwn(canonicalTargets, value)) throw new TypeError('Unsupported canonical verification target')
  return canonicalTargets[value]
}

export function reviewToken(value) {
  if (typeof value !== 'string' || !/^[0-9a-f]{64}$/.test(value)) throw new TypeError('Invalid review token')
  return value
}

function adaptVillage(dto, expectedId) {
  exactObject(dto, ['id', 'governorateId', 'localAuthorityId', 'nameAr', 'nameEn', 'nameOrigin', 'locationDescription',
    'latitude', 'longitude', 'elevationM', 'areaKm2', 'status', 'createdAt', 'updatedAt', 'archivedAt'], 'VillageResponse')
  const id = toRouteId(dto.id)
  if (expectedId !== undefined && id !== toRouteId(expectedId)) throw new TypeError('Mismatched village identity')
  if (!villageReviewStatuses.includes(dto.status)) throw new TypeError('Invalid village status')
  if ((dto.latitude === null) !== (dto.longitude === null)) throw new TypeError('Invalid village coordinates')
  return Object.freeze({ id, backendId: Number(id), governorateId: nullableId(dto.governorateId, 'governorate ID'),
    localAuthorityId: nullableId(dto.localAuthorityId, 'local authority ID'), nameAr: nullableText(dto.nameAr, 'Arabic name'),
    nameEn: nullableText(dto.nameEn, 'English name'), nameOrigin: nullableText(dto.nameOrigin, 'name origin'),
    locationDescription: nullableText(dto.locationDescription, 'location'), latitude: nullableNumber(dto.latitude, 'latitude', 90),
    longitude: nullableNumber(dto.longitude, 'longitude', 180), elevationM: nullableNumber(dto.elevationM, 'elevation', 10000),
    areaKm2: nullableNumber(dto.areaKm2, 'area', 10000000), status: dto.status,
    createdAt: instant(dto.createdAt, 'createdAt'), updatedAt: instant(dto.updatedAt, 'updatedAt'), archivedAt: instant(dto.archivedAt, 'archivedAt') })
}

function adaptVillageReview(dto, expectedId) {
  exactObject(dto, ['village', 'names', 'relations', 'sources', 'reviewToken'], 'VillageReviewResponse')
  if (!Array.isArray(dto.names) || !Array.isArray(dto.relations) || !Array.isArray(dto.sources)) throw new TypeError('Invalid village review collections')
  return Object.freeze({ record: adaptVillage(dto.village, expectedId), reviewToken: reviewToken(dto.reviewToken),
    names: Object.freeze([...dto.names]), relations: Object.freeze([...dto.relations]), sources: Object.freeze([...dto.sources]) })
}

function adaptPopulationReview(dto, expectedId) {
  exactObject(dto, ['record', 'reviewToken'], 'PopulationReviewResponse')
  const record = adaptPopulationRecord(dto.record)
  if (expectedId !== undefined && record.id !== toRouteId(expectedId)) throw new TypeError('Mismatched population identity')
  return Object.freeze({ record, reviewToken: reviewToken(dto.reviewToken) })
}

export function adaptCanonicalReview(dto, target, expectedId) {
  canonicalTarget(target)
  return target === 'village' ? adaptVillageReview(dto, expectedId) : adaptPopulationReview(dto, expectedId)
}

export function canonicalAction(review) {
  if (!review?.record?.status && !review?.record?.verificationStatus) throw new TypeError('Missing review record')
  const status = review.record.status ?? review.record.verificationStatus
  return status === 'DRAFT' ? 'verify' : 'reopen'
}

export function reopenReason(reason) {
  if (typeof reason !== 'string' || reason.trim().length === 0) throw new TypeError('Reopen reason required')
  return reason
}

export function canonicalMutationBody(action, review, reason) {
  const token = reviewToken(review?.reviewToken)
  if (action === 'verify' && canonicalAction(review) === 'verify') return Object.freeze({ reviewToken: token })
  if (action === 'reopen' && canonicalAction(review) === 'reopen') return Object.freeze({ reviewToken: token, reason: reopenReason(reason) })
  throw new TypeError('Unsupported canonical verification transition')
}

export function canonicalVerificationError(error, mutation = false) {
  if (error?.code === 'AUTH_REQUIRED' || error?.status === 401) return 'انتهت الجلسة. سجّل الدخول مجددًا.'
  if (error?.code === 'FORBIDDEN' || error?.status === 403) return 'تتطلب هذه الصفحة صلاحية ADMIN مؤكدة.'
  if (error?.code === 'UNAVAILABLE') return 'تتطلب هذه الصفحة وضع API؛ لا تُحاكي قرارات الاعتماد في وضع العرض التجريبي.'
  if (error?.status === 400) return 'تحقق من المعرّف أو البيانات المطلوبة ثم اطلب مراجعة جديدة.'
  if (error?.status === 404) return 'السجل المطلوب غير موجود.'
  if (error?.status === 409) return 'تعارضت حالة السجل أو رمز المراجعة. حدّث المراجعة وافحص المحتوى مجددًا.'
  if (mutation) return 'تعذّر تأكيد نتيجة الإجراء. اطلب مراجعة جديدة قبل أي محاولة أخرى.'
  return 'تعذّر تحميل المراجعة. أعد المحاولة.'
}

export function canonicalRecordId(value) {
  return toBackendId(String(value))
}
