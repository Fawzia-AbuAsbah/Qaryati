import { heritageAdminCapability, heritageAdminPermission } from './heritageAdminAccess.js'
import { villageDataMode } from './villageMode.js'
import { toBackendId } from './villageAdapters.js'
import { publicHeritageRequest, publicCultureTypes } from './publicHeritageAdapters.js'
import { adaptSourceCatalog } from './sourceContracts.js'
import { adaptHeritageAdminPage, adaptHeritageReview, adaptHeritageVillages, heritageModule,
  heritageMutationBody, heritageStatuses } from './heritageAdminContracts.js'

let nextInstance = 0

export function createHeritageAdminService({ request, getSession, mode = villageDataMode, capability = heritageAdminCapability } = {}) {
  if (typeof request !== 'function' || typeof getSession !== 'function') throw new TypeError('Authenticated session required')
  const { user, expiresAt } = getSession()
  const accessListeners = new Set()
  let denied = false
  const isCurrent = () => {
    const session = getSession()
    return session.status === 'authenticated' && session.user === user && session.expiresAt === expiresAt && expiresAt > Date.now()
  }
  const permissions = () => denied ? { read: false, reason: 'forbidden' }
    : heritageAdminPermission(isCurrent() ? getSession() : { status: 'anonymous' }, { mode, capability })
  async function send(path, options) {
    if (!permissions().read) throw Object.assign(new Error('Protected Heritage access denied'), { code: 'AUTH_REQUIRED' })
    options.signal?.throwIfAborted()
    let dto
    try { dto = await request(path, options) } catch (error) {
      if ([401, 403].includes(error?.status)) {
        denied = true
        accessListeners.forEach(listener => listener())
      }
      throw error
    }
    options.signal?.throwIfAborted()
    if (!permissions().read) throw Object.assign(new Error('Protected Heritage session changed'), { code: 'AUTH_REQUIRED' })
    return dto
  }
  return Object.freeze({ instanceKey: ++nextInstance, isCurrent, permissions,
    subscribeAccess(listener) { accessListeners.add(listener); return () => accessListeners.delete(listener) },
    async villages({ page = 0, search = '', signal } = {}) {
      const query = { ...publicHeritageRequest({ page, size: 20 }), search, sortBy: 'id', sortDir: 'asc' }
      if (typeof search !== 'string' || search.length > 180) throw new TypeError('Invalid village search')
      return adaptHeritageVillages(await send('/villages', { query, signal }), query)
    },
    async list(module, villageId, { page = 0, size = 20, heritageType = '', verificationStatus = '', signal } = {}) {
      const { route } = heritageModule(module)
      const query = { ...publicHeritageRequest({ page, size }), villageId: toBackendId(villageId) }
      if (heritageType || verificationStatus) {
        if (module !== 'culture' || (heritageType && !publicCultureTypes.includes(heritageType))
          || (verificationStatus && !heritageStatuses.includes(verificationStatus))) throw new TypeError('Invalid protected filters')
        if (heritageType) query.heritageType = heritageType
        if (verificationStatus) query.verificationStatus = verificationStatus
      }
      return adaptHeritageAdminPage(await send(`/${route}`, { query, signal }), module, { ...query, villageId })
    },
    async review(module, villageId, id, { signal } = {}) {
      toBackendId(villageId); toBackendId(id)
      return adaptHeritageReview(await send(`/${heritageModule(module).route}/${id}/review`, { signal }), module, { id, villageId })
    },
    async mutate(module, villageId, id, action, review, reason, { signal } = {}) {
      toBackendId(villageId); toBackendId(id)
      // Validate the displayed baseline, never fetch a replacement review/token here.
      const baseline = adaptHeritageReview(review, module, { id, villageId })
      const body = heritageMutationBody(action, baseline, reason)
      const result = adaptHeritageReview(await send(`/${heritageModule(module).route}/${id}/${action}`,
        { method: 'POST', body, signal }), module, { id, villageId })
      if (result.record.verificationStatus !== (action === 'verify' ? 'VERIFIED' : 'DRAFT')) throw new TypeError('Unexpected mutation status')
      return result
    },
    async sources({ signal } = {}) { return adaptSourceCatalog(await send('/sources', { signal })) },
  })
}
