import { useEffect, useId, useMemo, useState, useSyncExternalStore } from 'react'
import { createCanonicalVerificationState } from '../services/canonicalVerificationState.js'
import { canonicalTargets, canonicalAction, canonicalVerificationError } from '../services/canonicalVerificationContracts.js'
import { useCanonicalVerificationService } from '../services/useCanonicalVerificationService.js'
import '../styles/verification.css'
import '../styles/canonical-verification.css'

export default function CanonicalVerificationPage() {
  const service = useCanonicalVerificationService()
  return <>
    <div className="page-banner"><div className="shell"><h1>الاعتماد الرسمي</h1><p>مراجعة واعتماد القرى وسجلات السكان قبل إتاحتها العامة.</p></div></div>
    <section className="shell section canonical-verification" aria-label="مراجعة الاعتماد الرسمي">
      {!service?.permissions().read ? <div className="detail-panel" role="status"><h2>المراجعة غير متاحة حاليًا</h2>
        <p>تتطلب هذه الصفحة وضع API وجلسة ADMIN مؤكدة. لا تُحاكي قرارات الاعتماد في وضع العرض التجريبي.</p>
      </div> : <CanonicalWorkspace key={service.instanceKey} service={service} />}
    </section>
  </>
}

function CanonicalWorkspace({ service }) {
  const store = useMemo(() => createCanonicalVerificationState(service), [service])
  const state = useSyncExternalStore(store.subscribe, store.getSnapshot, store.getSnapshot)
  useEffect(() => { store.start(); return () => store.dispose() }, [store])
  return <><RecordSelector state={state} store={store} /><CanonicalReview state={state} store={store} /></>
}

function RecordSelector({ state, store }) {
  const prefix = useId(), [target, setTarget] = useState(state.target), [recordId, setRecordId] = useState(''), [invalid, setInvalid] = useState(false)
  function submit(event) {
    event.preventDefault()
    try { store.select(target, recordId); setInvalid(false) } catch { setInvalid(true) }
  }
  const busy = state.reviewStatus === 'loading' || state.mutationStatus === 'pending'
  return <form className="detail-panel verification-form canonical-selector" onSubmit={submit} noValidate>
    <h2>اختيار سجل للمراجعة</h2><p>يُحمّل الطلب لقطة مراجعة محمية ورمزًا قصير العمر. لا يظهر الرمز ولا يُحفظ في الواجهة.</p>
    <label htmlFor={`${prefix}-target`}>نوع السجل<select id={`${prefix}-target`} value={target} disabled={busy} onChange={event => { setTarget(event.target.value); setInvalid(false) }}>
      {Object.entries(canonicalTargets).map(([key, item]) => <option value={key} key={key}>{item.label}</option>)}</select></label>
    <label htmlFor={`${prefix}-id`}>معرّف السجل<input id={`${prefix}-id`} dir="ltr" inputMode="numeric" value={recordId} disabled={busy} aria-invalid={invalid}
      aria-describedby={invalid ? `${prefix}-id-error` : undefined} onChange={event => { setRecordId(event.target.value); setInvalid(false) }} /></label>
    {invalid && <p id={`${prefix}-id-error`} className="verification-error" role="alert">أدخل معرّفًا رقميًا موجبًا.</p>}
    <button className="button primary" type="submit" disabled={busy}>{busy ? 'جارٍ التحميل…' : 'تحميل المراجعة'}</button>
  </form>
}

const labels = Object.freeze({ DRAFT: 'مسودة', UNDER_REVIEW: 'قيد المراجعة', VERIFIED: 'معتمد', REJECTED: 'مرفوض', DISPUTED: 'متنازع عليه' })
function value(item) { return item === null || item === undefined || item === '' ? 'غير متاح' : String(item) }

export function CanonicalReview({ state, store }) {
  const pending = state.mutationStatus === 'pending', record = state.record
  const action = state.review ? canonicalAction(state.review) : null, actionLabel = action === 'verify' ? 'اعتماد السجل' : 'إعادة فتح السجل'
  const canSubmit = Boolean(state.review && state.reviewStatus === 'ready' && state.confirmed && !pending)
  return <section className="detail-panel canonical-review" aria-label="نتيجة مراجعة الاعتماد" aria-busy={state.reviewStatus === 'loading' || pending}>
    <h2>تفاصيل المراجعة</h2><p className="verification-notice">قرار الاعتماد الرسمي يغيّر الحالة فقط عبر المسار المحمي. لا تُرسل الواجهة أي حقول غير رمز المراجعة، أو سبب إعادة الفتح عند الحاجة.</p>
    {state.reviewStatus === 'idle' && <p>اختر نوع السجل ومعرّفه، ثم حمّل لقطة المراجعة.</p>}
    {state.reviewStatus === 'loading' && <p role="status">جارٍ تحميل لقطة المراجعة…</p>}
    {state.reviewStatus === 'required' && <p className="verification-notice">يلزم طلب مراجعة جديدة وفحص المحتوى قبل إجراء آخر.</p>}
    {state.reviewError && <div className="verification-error" role="alert"><p>{canonicalVerificationError(state.reviewError)}</p><button className="button outline" type="button" onClick={store.reload}>إعادة تحميل المراجعة</button></div>}
    {state.mutationError && <p className="verification-error" role="alert">{canonicalVerificationError(state.mutationError, true)}</p>}
    {state.success && <p role="status">{state.success === 'verify' ? 'تم اعتماد السجل، وجارٍ تحديث لقطة المراجعة.' : 'تمت إعادة فتح السجل للمراجعة، وجارٍ تحديث لقطة المراجعة.'}</p>}
    {record && <RecordDetails target={state.target} record={record} />}
    {state.review && <form className="verification-form canonical-action" onSubmit={event => { event.preventDefault(); store.submit(action) }}><fieldset disabled={pending || state.reviewStatus !== 'ready'}>
      <legend>{actionLabel}</legend>{action === 'reopen' && <label>سبب إعادة الفتح<textarea required rows={3} value={state.reason} onChange={event => store.setReason(event.target.value)} /></label>}
      <label className="canonical-confirm"><input type="checkbox" checked={state.confirmed} onChange={event => store.confirm(event.target.checked)} />راجعت التفاصيل المعروضة وأؤكد إجراء «{actionLabel}».</label>
      <button className="button primary" type="submit" disabled={!canSubmit}>{pending ? 'جارٍ إرسال الإجراء…' : actionLabel}</button>
    </fieldset></form>}
  </section>
}

function RecordDetails({ target, record }) {
  if (target === 'population') return <dl className="source-metadata canonical-metadata">
    <div><dt>معرّف السجل</dt><dd><bdi>{record.id}</bdi></dd></div><div><dt>معرّف القرية</dt><dd><bdi>{record.villageId}</bdi></dd></div><div><dt>سنة المرجع</dt><dd><bdi>{record.referenceYear}</bdi></dd></div><div><dt>تاريخ المرجع</dt><dd><bdi>{value(record.referenceDate)}</bdi></dd></div><div><dt>عدد السكان</dt><dd><bdi>{record.populationCount}</bdi></dd></div><div><dt>المنهجية</dt><dd>{value(record.methodology)}</dd></div><div><dt>المصدر</dt><dd><bdi>{value(record.sourceId)}</bdi></dd></div><div><dt>الحالة</dt><dd>{labels[record.verificationStatus] ?? record.verificationStatus}</dd></div><div><dt>ملاحظات المنهجية</dt><dd className="verification-text">{value(record.notes)}</dd></div>
  </dl>
  return <dl className="source-metadata canonical-metadata">
    <div><dt>معرّف القرية</dt><dd><bdi>{record.id}</bdi></dd></div><div><dt>الاسم العربي</dt><dd dir="auto">{value(record.nameAr)}</dd></div><div><dt>الاسم الإنجليزي</dt><dd dir="auto">{value(record.nameEn)}</dd></div><div><dt>المحافظة</dt><dd><bdi>{value(record.governorateId)}</bdi></dd></div><div><dt>الهيئة المحلية</dt><dd><bdi>{value(record.localAuthorityId)}</bdi></dd></div><div><dt>الموقع</dt><dd className="verification-text">{value(record.locationDescription)}</dd></div><div><dt>خط العرض</dt><dd><bdi>{value(record.latitude)}</bdi></dd></div><div><dt>خط الطول</dt><dd><bdi>{value(record.longitude)}</bdi></dd></div><div><dt>الحالة</dt><dd>{labels[record.status] ?? record.status}</dd></div><div><dt>مؤرشف</dt><dd>{record.archivedAt ? 'نعم' : 'لا'}</dd></div>
  </dl>
}
