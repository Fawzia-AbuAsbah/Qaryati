import { domainModule, adaptDomainList, adaptDomainRecord, domainRequestBody } from './domainManagementContracts.js'
import { domainManagementPermission } from './domainManagementAccess.js'
import { villageDataMode } from './villageMode.js'

let nextInstance = 0
export function createDomainManagementService({ request, getSession, mode = villageDataMode } = {}) {
  if (typeof request !== 'function' || typeof getSession !== 'function') throw new TypeError('Authenticated session required')
  const initial = getSession(), user = initial.user, expiresAt = initial.expiresAt, listeners = new Set(); let denied = false
  const isCurrent = () => { const s = getSession(); return s.status === 'authenticated' && s.user === user && s.expiresAt === expiresAt && expiresAt > Date.now() }
  const permissions = () => denied ? { read: false, write: false, remove: false, reason: 'FORBIDDEN' } : domainManagementPermission(isCurrent() ? getSession() : { status: 'anonymous' }, { mode })
  async function send(path, options, operation = 'read') {
    if (!permissions()[operation]) throw Object.assign(new Error('Domain management access denied'), { code: permissions().reason ?? 'AUTH_REQUIRED' })
    try { const dto = await request(path, options); options.signal?.throwIfAborted(); if (!permissions()[operation]) throw Object.assign(new Error('Session changed'), { code: 'AUTH_REQUIRED' }); return dto }
    catch (error) { if ([401, 403].includes(error?.status)) { denied = true; listeners.forEach(fn => fn()) }; throw error }
  }
  return Object.freeze({ instanceKey: ++nextInstance, isCurrent, permissions, subscribeAccess(fn) { listeners.add(fn); return () => listeners.delete(fn) },
    async list(module, villageId, { signal } = {}) { const cfg = domainModule(module); let filter; if (villageId !== '' && villageId != null) { try { filter = canonicalId(villageId) } catch { throw Object.assign(new TypeError('Invalid village filter'), { code: 'VALIDATION' }) } } if (cfg.requiredVillageFilter && !filter) throw Object.assign(new TypeError('Village filter required'), { code: 'VALIDATION' }); const path = module === 'villageAgriculture' ? `${cfg.route}/village/${filter}` : cfg.route; const query = module === 'activities' || module === 'facilities' ? (filter ? { villageId: filter } : {}) : undefined; return adaptDomainList(module, await send(path, { query, signal }), filter) },
    async detail(module, id, { signal } = {}) { const cfg = domainModule(module), backendId = canonicalId(id); return adaptDomainRecord(module, await send(`${cfg.route}/${backendId}`, { signal }), backendId) },
    async create(module, draft, { signal } = {}) { const cfg = domainModule(module); return adaptDomainRecord(module, await send(cfg.route, { method: 'POST', body: domainRequestBody(module, draft), signal }, 'write')) },
    async update(module, id, draft, { signal } = {}) { const cfg = domainModule(module), backendId = canonicalId(id); return adaptDomainRecord(module, await send(`${cfg.route}/${backendId}`, { method: 'PUT', body: domainRequestBody(module, draft), signal }, 'write'), backendId) },
    async remove(module, id, { signal } = {}) { const cfg = domainModule(module), backendId = canonicalId(id); await send(`${cfg.route}/${backendId}`, { method: 'DELETE', signal }, 'remove') },
  })
}

function canonicalId(value) { if (!/^[1-9]\d*$/.test(String(value))) throw new TypeError('Invalid ID'); const id = Number(value); if (!Number.isSafeInteger(id)) throw new TypeError('Invalid ID'); return id }
