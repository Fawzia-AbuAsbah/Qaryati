import { apiClient } from './apiClient.js'
import { toBackendId } from './villageAdapters.js'
import { adaptPublicVillageDetail } from './publicVillageAdapters.js'
import { createVillageAccess, publicVillageCapabilities, villageDataMode, VillageAccessError } from './villageMode.js'
import { getVillage as getMockVillage } from './villageService.js'
import { adaptPublicGovernorateCatalogue, adaptPublicLocalAuthorityCatalogue } from './publicGeographicCatalogueAdapters.js'
import { adaptPublicPopulationPage, publicPopulationRequest } from './publicPopulationAdapters.js'
import { publicVillageSectionCapabilities } from './villageMode.js'

function villageId(routeId) {
  try { return toBackendId(routeId) } catch { throw new VillageAccessError('INVALID_VILLAGE_ID') }
}

export function createVillageDetailsService({ mode = 'mock', identityVerified = publicVillageCapabilities.identity,
  geographicCataloguesVerified = publicVillageCapabilities.geographicCatalogues,
  request = apiClient, mockGet = getMockVillage } = {}) {
  const access = createVillageAccess({ mode, contractVerified: identityVerified })
  function requireCatalogues() {
    access.requireApi()
    if (geographicCataloguesVerified !== true) throw new VillageAccessError('PUBLIC_CATALOGUES_UNCONFIRMED')
  }
  async function getVillage(routeId, options = {}) {
    const { signal } = options
    signal?.throwIfAborted()
    if (mode === 'mock') {
      const result = await mockGet(routeId)
      signal?.throwIfAborted()
      return result
    }
    const id = villageId(routeId)
    access.requireApi()
    if (Object.keys(options).some(key => key !== 'signal')) throw new TypeError('Public detail accepts no query or authentication options')
    let dto
    try { dto = await request(`/public/villages/${id}`, { signal }) } catch (error) {
      signal?.throwIfAborted()
      if (error.status === 404) return null
      throw error
    }
    signal?.throwIfAborted()
    const village = adaptPublicVillageDetail(dto)
    if (village.backendId !== id) throw new TypeError('Village response ID does not match the route')
    return village
  }
  async function getGovernorates({ signal } = {}) {
    signal?.throwIfAborted(); requireCatalogues()
    const dto = await request('/public/governorates', { signal })
    signal?.throwIfAborted()
    return adaptPublicGovernorateCatalogue(dto).items
  }
  async function getLocalAuthorities({ governorateId, signal } = {}) {
    signal?.throwIfAborted(); requireCatalogues()
    const query = governorateId == null || governorateId === '' ? undefined : { governorateId: toBackendId(String(governorateId)) }
    const dto = await request('/public/local-authorities', { query, signal })
    signal?.throwIfAborted()
    return adaptPublicLocalAuthorityCatalogue(dto).items
  }
  async function getPublicPopulation(routeId, options = {}) {
    const { page = 0, size = 20, signal } = options
    signal?.throwIfAborted()
    const id = villageId(routeId)
    access.requireApi()
    if (publicVillageSectionCapabilities.population !== true) throw new VillageAccessError('PUBLIC_POPULATION_UNCONFIRMED')
    if (Object.keys(options).some(key => !['page', 'size', 'signal'].includes(key))) throw new TypeError('Public population accepts only pagination and cancellation options')
    const requested = publicPopulationRequest({ page, size })
    const dto = await request(`/public/villages/${id}/population-records`, { query: requested, signal })
    signal?.throwIfAborted()
    return adaptPublicPopulationPage(dto, requested)
  }
  async function listSection(routeId, _section, { signal } = {}) {
    if (_section === 'population') return getPublicPopulation(routeId, { signal })
    signal?.throwIfAborted(); villageId(routeId); access.requireApi()
    // Existing protected handlers are not public section contracts.
    throw new VillageAccessError('UNAVAILABLE_SECTION')
  }
  return {
    mode, available: access.available, getVillage, getGovernorates, getLocalAuthorities,
    listGovernorates: getGovernorates, listLocalAuthorities: getLocalAuthorities,
    getPublicPopulation, listSection,
  }
}

export const villageDetailsService = createVillageDetailsService({ mode: villageDataMode })
