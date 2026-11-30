import { canonicalTarget, adaptCanonicalReview, canonicalMutationBody, canonicalRecordId } from './canonicalVerificationContracts.js'
import { canonicalVerificationPermission } from './canonicalVerificationAccess.js'
import { villageDataMode } from './villageMode.js'

let nextInstance = 0

export function createCanonicalVerificationService({ request, getSession, mode = villageDataMode } = {}) {
  if (typeof request !== 'function' || typeof getSession !== 'function') throw new TypeError('Authenticated session required')
  const initial = getSession(), user = initial.user, expiresAt = initial.expiresAt, listeners = new Set()
  let denied = false
  const isCurrent = () => {
    const session = getSession()
    return session.status === 'authenticated' && session.user === user && session.expiresAt === expiresAt && expiresAt > Date.now()
  }
  const permissions = () => denied ? { read: false, reason: 'FORBIDDEN' }
    : canonicalVerificationPermission(isCurrent() ? getSession() : { status: 'anonymous' }, { mode })
  async function send(path, options) {
    if (!permissions().read) throw Object.assign(new Error('Canonical verification access denied'), { code: permissions().reason ?? 'AUTH_REQUIRED' })
    options.signal?.throwIfAborted()
    try {
      const result = await request(path, options)
      options.signal?.throwIfAborted()
      if (!permissions().read) throw Object.assign(new Error('Canonical verification session changed'), { code: 'AUTH_REQUIRED' })
      return result
    } catch (error) {
      if ([401, 403].includes(error?.status)) { denied = true; listeners.forEach(listener => listener()) }
      throw error
    }
  }
  return Object.freeze({ instanceKey: ++nextInstance, isCurrent, permissions,
    subscribeAccess(listener) { listeners.add(listener); return () => listeners.delete(listener) },
    async review(target, id, { signal } = {}) {
      const route = canonicalTarget(target).route, backendId = canonicalRecordId(id)
      return adaptCanonicalReview(await send(`${route}/${backendId}/review`, { signal }), target, backendId)
    },
    async mutate(target, id, action, review, reason, { signal } = {}) {
      const route = canonicalTarget(target).route, backendId = canonicalRecordId(id)
      const body = canonicalMutationBody(action, review, reason)
      const result = adaptCanonicalReview(await send(`${route}/${backendId}/${action}`, { method: 'POST', body, signal }), target, backendId)
      const status = result.record.status ?? result.record.verificationStatus
      if (status !== (action === 'verify' ? 'VERIFIED' : 'DRAFT')) throw new TypeError('Unexpected canonical verification result')
      return result
    },
  })
}
