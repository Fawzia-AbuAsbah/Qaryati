import { authAccessDecision } from './authAccess.js'
import { villageDataMode } from './villageMode.js'

// Canonical verification changes domain status. Keep it unavailable in Mock Mode.
export const canonicalVerificationCapability = true
export const canonicalVerificationEnabled = canonicalVerificationCapability && villageDataMode === 'api'

export function canonicalVerificationPermission(session, { mode = villageDataMode, capability = canonicalVerificationCapability } = {}) {
  if (mode !== 'api' || capability !== true) return { read: false, reason: 'UNAVAILABLE' }
  const decision = authAccessDecision(session, { requiredRoles: ['ADMIN'] })
  return { read: decision === 'allow', reason: decision === 'allow' ? null : decision }
}
