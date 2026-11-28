import { useEffect, useState } from 'react'

const unavailable = Object.freeze({ status: 'unavailable', items: Object.freeze([]), error: null })
const idle = Object.freeze({ status: 'idle', items: Object.freeze([]), error: null })

function loading() { return { status: 'loading', items: [], error: null } }
function ready(items) { return { status: items.length ? 'ready' : 'empty', items, error: null } }
function failed(error) { return { status: 'error', items: [], error } }

function loadCatalogue(task, onReady, onFailure) {
  const controller = new AbortController()
  let active = true
  Promise.resolve().then(() => active ? task(controller.signal) : null).then(items => {
    if (active) onReady(ready(items))
  }).catch(error => {
    if (active && !controller.signal.aborted) onFailure(failed(error))
  })
  return () => { active = false; controller.abort() }
}

function governorateState(apiAvailable, service, result) {
  if (!apiAvailable) return unavailable
  return result?.service === service ? result.state : loading()
}

function localAuthorityState(apiAvailable, service, governorateId, result) {
  if (!apiAvailable || governorateId === null || governorateId === '') return idle
  return result?.service === service && result.governorateId === governorateId ? result.state : loading()
}

// Catalogue requests are independent from village-list requests: a catalogue outage
// must not hide otherwise available public village results.
export function usePublicGeographicCatalogues({ service, governorateId = null }) {
  const [governorateResult, setGovernorateResult] = useState(null)
  const [localAuthorityResult, setLocalAuthorityResult] = useState(null)
  const apiAvailable = service?.mode === 'api' && service.available

  useEffect(() => {
    if (!apiAvailable) return undefined
    return loadCatalogue(signal => service.listGovernorates({ signal }),
      state => setGovernorateResult({ service, state }),
      state => setGovernorateResult({ service, state }))
  }, [apiAvailable, service])

  useEffect(() => {
    if (!apiAvailable || governorateId === null || governorateId === '') return undefined
    return loadCatalogue(signal => service.listLocalAuthorities({ governorateId, signal }),
      state => setLocalAuthorityResult({ service, governorateId, state }),
      state => setLocalAuthorityResult({ service, governorateId, state }))
  }, [apiAvailable, governorateId, service])

  return {
    governorates: governorateState(apiAvailable, service, governorateResult),
    localAuthorities: localAuthorityState(apiAvailable, service, governorateId, localAuthorityResult),
  }
}

export function catalogueName(catalogue, backendId) {
  return catalogue?.items?.find(item => item.backendId === backendId)?.name ?? null
}
