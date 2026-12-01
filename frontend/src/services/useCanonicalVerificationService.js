import { useMemo } from 'react'
import { useAuth } from '../auth/useAuth.js'
import { canonicalVerificationPermission } from './canonicalVerificationAccess.js'
import { createCanonicalVerificationService } from './canonicalVerificationService.js'

export function useCanonicalVerificationService() {
  const auth = useAuth()
  const { request, getSnapshot, user, expiresAt } = auth
  const allowed = canonicalVerificationPermission(auth).read
  return useMemo(() => allowed && user && expiresAt ? createCanonicalVerificationService({ request, getSession: getSnapshot }) : null,
    [allowed, request, getSnapshot, user, expiresAt])
}
