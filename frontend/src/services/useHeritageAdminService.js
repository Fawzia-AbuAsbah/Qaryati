import { useMemo } from 'react'
import { useAuth } from '../auth/useAuth.js'
import { heritageAdminPermission } from './heritageAdminAccess.js'
import { createHeritageAdminService } from './heritageAdminService.js'

export function useHeritageAdminService() {
  const auth = useAuth()
  const { request, getSnapshot, user, expiresAt } = auth
  const allowed = heritageAdminPermission(auth).read
  return useMemo(() => allowed && user && expiresAt ? createHeritageAdminService({ request, getSession: getSnapshot }) : null,
    [allowed, request, getSnapshot, user, expiresAt])
}
