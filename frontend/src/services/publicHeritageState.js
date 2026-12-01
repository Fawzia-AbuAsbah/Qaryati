import { createLatestExplorerRequest } from './explorerRequest.js'
import { toBackendId } from './villageAdapters.js'

// One village/section owns one request runner, page and retry. No shared result cache.
export function createPublicHeritageState(service, villageId, section) {
  toBackendId(villageId)
  const initial = Object.freeze({ status: 'loading', page: 0, data: null, error: null })
  const reads = createLatestExplorerRequest(), listeners = new Set()
  let state = initial, task = null, active = false
  function publish(next) {
    state = Object.freeze(next)
    for (const listener of listeners) listener()
  }
  function load(page = state.page) {
    active = true
    publish({ status: 'loading', page, data: null, error: null })
    task = reads.run(signal => service.getSection(villageId, section,
      section === 'historicalOverview' ? { signal } : { page, size: 20, signal }), {
      onSuccess: data => { if (active) publish({ status: 'ready', page, data, error: null }) },
      onError: error => { if (active) publish({ status: 'error', page, data: null, error }) },
    })
    return task
  }
  return Object.freeze({
    getSnapshot: () => state,
    subscribe(listener) { listeners.add(listener); return () => listeners.delete(listener) },
    load,
    retry() { return state.status === 'error' ? load() : null },
    goToPage(page) {
      if (section === 'historicalOverview' || state.status !== 'ready' || !Number.isInteger(page)
        || page < 0 || page === state.page || (page !== 0 && page >= state.data.totalPages)) return null
      return load(page)
    },
    dispose() {
      active = false; task?.cancel(); task = null
      publish(initial)
    },
  })
}
