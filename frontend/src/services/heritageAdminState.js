import { createLatestExplorerRequest } from './explorerRequest.js'
import { createSourceMutation } from './sourceMutation.js'
import { heritageModule, heritageMutationBody } from './heritageAdminContracts.js'
import { toBackendId } from './villageAdapters.js'

const reviewInitial = { selectedId: '', reviewStatus: 'idle', review: null, record: null, reviewError: null,
  sourcesStatus: 'idle', sources: null, sourcesError: null, confirmed: false, reason: '',
  mutationStatus: 'idle', mutationError: null, success: null }
const initial = Object.freeze({ villageId: '', module: 'overviews', page: 0, heritageType: '', verificationStatus: '',
  listStatus: 'idle', records: null, listError: null, ...reviewInitial })

export function createHeritageAdminState(service) {
  const lists = createLatestExplorerRequest(), reviews = createLatestExplorerRequest(), sourceReads = createLatestExplorerRequest()
  const listeners = new Set()
  let state = initial, active = false, listTask, reviewTask, sourceTask, unsubscribeAccess
  const live = () => active && service.isCurrent() && service.permissions().read
  const mutations = createSourceMutation(live)
  function clearProtected() {
    active = false; listTask?.cancel(); reviewTask?.cancel(); sourceTask?.cancel(); mutations.cancel()
    state = initial; listeners.forEach(listener => listener())
  }
  function publish(patch) {
    if (!live()) return
    state = Object.freeze({ ...state, ...patch })
    listeners.forEach(listener => listener())
  }
  function clearReview() {
    reviewTask?.cancel(); sourceTask?.cancel(); mutations.cancel()
    publish(reviewInitial)
  }
  function sourceList() {
    publish({ sourcesStatus: 'loading', sources: null, sourcesError: null, confirmed: false })
    sourceTask = sourceReads.run(signal => service.sources({ signal }), {
      onSuccess: catalog => publish({ sourcesStatus: 'ready', sources: Object.freeze(catalog.filter(source => state.record?.sourceIds.includes(source.backendId))), sourcesError: null }),
      onError: sourcesError => publish({ sourcesStatus: 'error', sources: null, sourcesError }),
    })
    return sourceTask
  }
  function list(preserveReview = false) {
    if (!live() || !state.villageId) return null
    if (!preserveReview) clearReview()
    const { module, villageId, page, heritageType, verificationStatus } = state
    publish({ listStatus: 'loading', records: null, listError: null })
    listTask = lists.run(signal => service.list(module, villageId, { page, size: 20, heritageType, verificationStatus, signal }), {
      onSuccess: records => publish({ listStatus: 'ready', records, listError: null }),
      onError: listError => publish({ listStatus: 'error', records: null, listError }),
    })
    return listTask
  }
  function mayVerify() {
    return state.sourcesStatus === 'ready' && state.record?.sourceIds.length > 0
      && state.record.sourceIds.every(id => id > 0 && state.sources.some(source => source.backendId === id))
  }
  return Object.freeze({
    getSnapshot: () => live() ? state : initial,
    subscribe(listener) { listeners.add(listener); return () => listeners.delete(listener) },
    start() { active = true; unsubscribeAccess?.(); unsubscribeAccess = service.subscribeAccess?.(clearProtected) },
    selectVillage(villageId) {
      toBackendId(villageId)
      if (!live()) return null
      listTask?.cancel(); clearReview()
      publish({ villageId, page: 0, heritageType: '', verificationStatus: '', records: null })
      return list()
    },
    selectModule(module) {
      heritageModule(module)
      if (!live()) return null
      listTask?.cancel(); clearReview()
      publish({ module, page: 0, heritageType: '', verificationStatus: '', records: null })
      return list()
    },
    filter(heritageType, verificationStatus) {
      if (!live() || state.module !== 'culture') return null
      listTask?.cancel(); clearReview()
      publish({ heritageType, verificationStatus, page: 0 })
      return list()
    },
    page(page) {
      if (!live() || state.listStatus !== 'ready' || !Number.isSafeInteger(page) || page < 0
        || page === state.page || (page !== 0 && page >= state.records.totalPages)) return null
      publish({ page }); return list()
    },
    reloadList: () => list(Boolean(state.success)),
    selectRecord(id) {
      if (live() && id === '') { clearReview(); return true }
      if (!live() || !state.records?.items.some(record => String(record.id) === id)) return false
      clearReview(); publish({ selectedId: id }); return true
    },
    review() {
      if (!live() || !state.selectedId || state.mutationStatus === 'pending') return null
      const { module, villageId, selectedId } = state
      reviewTask?.cancel(); sourceTask?.cancel()
      publish({ review: null, record: null, reviewStatus: 'loading', reviewError: null,
        sourcesStatus: 'idle', sources: null, sourcesError: null, confirmed: false, mutationError: null })
      reviewTask = reviews.run(signal => service.review(module, villageId, selectedId, { signal }), {
        onSuccess: review => { publish({ review, record: review.record, reviewStatus: 'ready' }); sourceList() },
        onError: reviewError => publish({ reviewStatus: 'error', reviewError }),
      })
      return reviewTask
    },
    reloadSources() { return live() && state.record ? sourceList() : null },
    setReason(reason) { if (live() && state.mutationStatus !== 'pending') publish({ reason, confirmed: false }) },
    confirm(confirmed) {
      if (live() && state.reviewStatus === 'ready' && state.review && state.mutationStatus !== 'pending')
        publish({ confirmed: confirmed === true && (state.record.verificationStatus !== 'DRAFT' || mayVerify()) })
    },
    submit(action) {
      if (!live() || !state.review || state.reviewStatus !== 'ready' || !state.confirmed || state.mutationStatus === 'pending') return null
      const { module, villageId, selectedId, review, reason } = state
      try {
        heritageMutationBody(action, review, reason)
        if (action === 'verify' && !mayVerify()) return null
        const task = mutations.run(signal => service.mutate(module, villageId, selectedId, action, review, reason, { signal }), {
          onSuccess: result => {
            // The mutation outcome is independent of the following GET list refresh.
            publish({ record: result.record, review: null, reviewStatus: 'required', confirmed: false,
              mutationStatus: 'success', mutationError: null, success: action, reason: action === 'reopen' ? '' : reason })
            list(true)
          },
          onError: mutationError => {
            const denied = [401, 403, 404].includes(mutationError?.status)
            publish({ review: null, reviewStatus: 'required', confirmed: false, mutationStatus: 'error', mutationError,
              ...(denied ? { record: null, sources: null, records: null, listStatus: 'error', listError: mutationError } : {}) })
          },
        })
        publish({ mutationStatus: 'pending', mutationError: null, success: null, confirmed: false })
        return task
      } catch (mutationError) {
        publish({ mutationError, confirmed: false })
        return null
      }
    },
    dispose() {
      unsubscribeAccess?.(); unsubscribeAccess = null; clearProtected()
    },
  })
}
