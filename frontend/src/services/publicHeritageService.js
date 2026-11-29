import { apiClient } from './apiClient.js'
import { toBackendId } from './villageAdapters.js'
import { createVillageAccess, publicVillageCapabilities, publicVillageSectionCapabilities,
  villageDataMode, VillageAccessError } from './villageMode.js'
import { adaptPublicHistoricalOverview, adaptPublicHeritagePage, publicHeritageRequest } from './publicHeritageAdapters.js'

const routes = Object.freeze({ historicalOverview: 'historical-overview', historicalEvents: 'historical-events',
  heritageSites: 'heritage-sites', culturalHeritage: 'cultural-heritage' })

export function createPublicHeritageService({ mode = 'mock', identityVerified = publicVillageCapabilities.identity,
  capabilities = publicVillageSectionCapabilities, request = apiClient } = {}) {
  const access = createVillageAccess({ mode, contractVerified: identityVerified })
  const supports = section => mode === 'api' && access.available && Object.hasOwn(routes, section)
    && capabilities[section] === true
  async function getSection(routeId, section, options = {}) {
    const { signal } = options
    signal?.throwIfAborted()
    let id
    try { id = toBackendId(routeId) } catch { throw new VillageAccessError('INVALID_VILLAGE_ID') }
    access.requireApi()
    if (!supports(section)) throw new VillageAccessError('UNAVAILABLE_SECTION')
    const singleton = section === 'historicalOverview'
    const allowed = singleton ? ['signal'] : ['page', 'size', 'signal']
    if (Object.keys(options).some(key => !allowed.includes(key)))
      throw new TypeError('Public Heritage accepts only supported pagination and cancellation options')
    const requested = singleton ? null : publicHeritageRequest(options)
    const dto = await request(`/public/villages/${id}/${routes[section]}`,
      singleton ? { signal } : { query: requested, signal })
    signal?.throwIfAborted()
    return singleton ? adaptPublicHistoricalOverview(dto) : adaptPublicHeritagePage(dto, section, requested)
  }
  return Object.freeze({ mode, available: access.available, supports, getSection })
}

export const publicHeritageService = createPublicHeritageService({ mode: villageDataMode })
