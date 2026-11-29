import { authAccessDecision } from './authAccess.js'
import { villageDataMode } from './villageMode.js'

export const heritageAdminCapability = true
export const heritageAdminEnabled = heritageAdminCapability && villageDataMode === 'api'

export function heritageAdminPermission(session, { mode = villageDataMode, capability = heritageAdminCapability } = {}) {
  if (mode !== 'api' || capability !== true) return { read: false, reason: 'UNAVAILABLE' }
  const decision = authAccessDecision(session, { requiredRoles: ['ADMIN'] })
  return { read: decision === 'allow', reason: decision === 'allow' ? null : decision }
}
