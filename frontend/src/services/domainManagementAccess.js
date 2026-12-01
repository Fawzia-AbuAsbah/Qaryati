import { authAccessDecision } from './authAccess.js'
import { villageDataMode } from './villageMode.js'

export const domainManagementEnabled = villageDataMode === 'api'
export function domainManagementPermission(session, { mode = villageDataMode } = {}) {
  if (mode !== 'api') return { read: false, write: false, remove: false, reason: 'UNAVAILABLE' }
  const read = authAccessDecision(session, { requiredRoles: ['VIEWER', 'EDITOR', 'ADMIN'] })
  if (read !== 'allow') return { read: false, write: false, remove: false, reason: read }
  const write = authAccessDecision(session, { requiredRoles: ['EDITOR', 'ADMIN'] }) === 'allow'
  const remove = authAccessDecision(session, { requiredRoles: ['ADMIN'] }) === 'allow'
  return { read: true, write, remove, reason: null }
}
