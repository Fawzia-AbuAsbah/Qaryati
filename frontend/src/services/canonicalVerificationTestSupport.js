import { createCanonicalVerificationService } from './canonicalVerificationService.js'

export const token = 'a'.repeat(64)
export const admin = () => ({ status: 'authenticated', expiresAt: Date.now() + 3600000, checking: false, rolesStale: false,
  user: Object.freeze({ username: 'admin', roles: Object.freeze(['ADMIN']), rolesVerified: true }) })

export function village(status = 'DRAFT', id = 7) {
  return { id, governorateId: 2, localAuthorityId: 3, nameAr: 'قرية تجريبية', nameEn: 'Test Village', nameOrigin: null,
    locationDescription: 'موقع تجريبي', latitude: 31.5, longitude: 35.2, elevationM: null, areaKm2: 4.2, status,
    createdAt: '2026-11-30T12:00:00Z', updatedAt: '2026-11-30T12:00:00Z', archivedAt: null }
}

export function population(status = 'DRAFT', id = 9) {
  return { id, villageId: 7, referenceYear: 2024, referenceDate: '2024-01-01', populationCount: 1234,
    methodology: 'CENSUS', sourceId: 12, notes: 'ملاحظة منهجية', verificationStatus: status,
    createdAt: '2026-11-30T12:00:00Z', updatedAt: '2026-11-30T12:00:00Z' }
}

export function review(target, status = 'DRAFT', id) {
  return target === 'village' ? { village: village(status, id ?? 7), names: [], relations: [], sources: [], reviewToken: token }
    : { record: population(status, id ?? 9), reviewToken: token }
}

export function deferred() {
  let resolve, reject
  const promise = new Promise((yes, no) => { resolve = yes; reject = no })
  return { promise, resolve, reject }
}

export function fixture({ mode = 'api' } = {}) {
  let session = admin(), handler = null
  const calls = []
  const service = createCanonicalVerificationService({ mode, getSession: () => session, request: async (path, init) => {
    calls.push({ path, init })
    if (handler) return handler(path, init)
    const target = path.startsWith('/villages/') ? 'village' : 'population'
    const id = Number(path.split('/')[2])
    if (path.endsWith('/verify')) return review(target, 'VERIFIED', id)
    if (path.endsWith('/reopen')) return review(target, 'DRAFT', id)
    return review(target, 'DRAFT', id)
  } })
  return { service, calls, session: value => { session = value }, handle: value => { handler = value }, getSession: () => session }
}

export async function flush() { for (let index = 0; index < 12; index++) await Promise.resolve() }
