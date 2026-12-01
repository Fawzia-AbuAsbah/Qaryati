import { createHeritageAdminService } from './heritageAdminService.js'

export const token = 'a'.repeat(64)
export const modules = ['overviews', 'events', 'sites', 'culture']
export const routes = ['village-historical-overviews', 'historical-events', 'heritage-sites', 'cultural-heritage']
export function record(module, status = 'DRAFT', id = 3, villageId = 42) {
  const common = { id, villageId, verificationStatus: status, sourceIds: [12] }
  switch (module) {
    case 'overviews': return { ...common, overview: '  محتوى المراجعة\n', updatedAt: '2026-11-29T12:00:00Z' }
    case 'events': return { ...common, title: 'حدث', description: 'الوصف الكامل', eventDate: null,
      yearFrom: 1948, yearTo: null, datePrecision: 'YEAR', createdAt: '2026-11-29T12:00:00Z' }
    case 'sites': return { ...common, name: 'عين', siteType: 'SPRING', description: null,
      latitude: 31.25, longitude: 35.1, conditionNotes: 'ملاحظات خاصة للمراجعة' }
    case 'culture': return { ...common, name: 'تطريز', heritageType: 'CRAFT', description: 'وصف التراث' }
  }
}
export const sourceDto = { id: 12, title: 'مصدر تجريبي للاختبار', publisher: null, author: 'مؤلف', sourceType: 'BOOK',
  url: 'https://example.test/reference', publicationDate: null, accessedAt: null, citation: '<script>citation</script>', createdAt: '2026-11-29T12:00:00Z' }
export const source = { ...sourceDto, id: '12', backendId: 12 }
export const envelope = (module, status = 'DRAFT') => ({ record: record(module, status), reviewToken: token })
export const page = (module, status = 'DRAFT', page = 0) => ({ content: [record(module, status)], page, size: 20, totalElements: page * 20 + 1, totalPages: page + 1 })
export const admin = () => ({ status: 'authenticated', expiresAt: Date.now() + 3600000, checking: false, rolesStale: false,
  user: Object.freeze({ username: 'member', roles: Object.freeze(['ADMIN']), rolesVerified: true }) })
export function deferred() {
  let resolve, reject
  const promise = new Promise((yes, no) => { resolve = yes; reject = no })
  return { promise, resolve, reject }
}
export function serviceFixture(options = {}) {
  let session = admin(), status = 'DRAFT', handler = null
  const calls = []
  const service = createHeritageAdminService({ mode: 'api', getSession: () => session, ...options,
    request: async (path, init) => {
      calls.push({ path, init })
      if (handler) return handler(path, init)
      if (path === '/sources') return [sourceDto]
      const module = modules[routes.indexOf(path.split('/')[1])]
      if (path.endsWith('/verify')) status = 'VERIFIED'
      if (path.endsWith('/reopen')) status = 'DRAFT'
      if (/\/(review|verify|reopen)$/.test(path)) return { record: record(module, status), reviewToken: token }
      return page(module, status, init.query.page)
    } })
  return { service, calls, getSession: () => session, session(value) { session = value },
    status(value) { status = value }, handle(value) { handler = value } }
}
export async function flush() { for (let index = 0; index < 12; index++) await Promise.resolve() }
