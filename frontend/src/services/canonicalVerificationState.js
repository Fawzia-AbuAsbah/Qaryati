import { createLatestExplorerRequest } from './explorerRequest.js'
import { createSourceMutation } from './sourceMutation.js'
import { canonicalRecordId, canonicalMutationBody } from './canonicalVerificationContracts.js'

const initial = Object.freeze({ target: 'village', recordId: '', reviewStatus: 'idle', review: null, record: null,
  reviewError: null, mutationStatus: 'idle', mutationError: null, confirmed: false, reason: '', success: null })

export function createCanonicalVerificationState(service) {
  const reads = createLatestExplorerRequest(), listeners = new Set()
  let state = initial, active = false, readTask, unsubscribe
  const live = () => active && service.isCurrent() && service.permissions().read
  const mutations = createSourceMutation(live)
  function publish(patch) { if (live()) { state = Object.freeze({ ...state, ...patch }); listeners.forEach(listener => listener()) } }
  function load(preserveSuccess = false) {
    if (!live() || !state.recordId || state.mutationStatus === 'pending') return null
    const { target, recordId } = state
    readTask?.cancel(); mutations.cancel()
    publish({ reviewStatus: 'loading', review: null, record: null, reviewError: null, mutationStatus: 'idle', mutationError: null, confirmed: false, reason: '', ...(preserveSuccess ? {} : { success: null }) })
    readTask = reads.run(signal => service.review(target, recordId, { signal }), {
      onSuccess: review => publish({ reviewStatus: 'ready', review, record: review.record, reviewError: null }),
      onError: reviewError => publish({ reviewStatus: 'error', reviewError }),
    })
    return readTask
  }
  function clearProtected() { active = false; readTask?.cancel(); mutations.cancel(); state = initial; listeners.forEach(listener => listener()) }
  return Object.freeze({
    getSnapshot: () => live() ? state : initial,
    subscribe(listener) { listeners.add(listener); return () => listeners.delete(listener) },
    start() { active = true; unsubscribe?.(); unsubscribe = service.subscribeAccess?.(clearProtected) },
    select(target, recordId) {
      canonicalRecordId(recordId)
      if (!live()) return null
      if (!['village', 'population'].includes(target)) throw new TypeError('Unsupported canonical target')
      readTask?.cancel(); mutations.cancel()
      publish({ ...initial, target, recordId: String(recordId) })
      return load()
    },
    reload: () => load(true),
    setReason(reason) { if (live() && state.mutationStatus !== 'pending') publish({ reason, confirmed: false }) },
    confirm(value) { if (live() && state.reviewStatus === 'ready' && state.review && state.mutationStatus !== 'pending') publish({ confirmed: value === true }) },
    submit(action) {
      if (!live() || !state.review || state.reviewStatus !== 'ready' || !state.confirmed || state.mutationStatus === 'pending') return null
      const { target, recordId, review, reason } = state
      try { canonicalMutationBody(action, review, reason) } catch (mutationError) { publish({ mutationError, confirmed: false }); return null }
      const task = mutations.run(signal => service.mutate(target, recordId, action, review, reason, { signal }), {
        onSuccess: result => {
          publish({ record: result.record, review: null, reviewStatus: 'required', mutationStatus: 'success', mutationError: null,
            confirmed: false, reason: '', success: action })
          load(true)
        },
        onError: mutationError => publish({ review: null, reviewStatus: 'required', confirmed: false, mutationStatus: 'error', mutationError }),
      })
      publish({ mutationStatus: 'pending', mutationError: null, confirmed: false, success: null })
      return task
    },
    dispose() { unsubscribe?.(); unsubscribe = null; clearProtected() },
  })
}
