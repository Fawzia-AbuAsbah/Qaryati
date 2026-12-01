import { useMemo } from 'react'
import { useAuth } from '../auth/useAuth.js'
import { domainManagementPermission } from './domainManagementAccess.js'
import { createDomainManagementService } from './domainManagementService.js'
export function useDomainManagementService() { const auth = useAuth(), { request, getSnapshot, user, expiresAt } = auth; const allowed = domainManagementPermission(auth).read; return useMemo(() => allowed && user && expiresAt ? createDomainManagementService({ request, getSession: getSnapshot }) : null, [allowed, request, getSnapshot, user, expiresAt]) }
