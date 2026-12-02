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
    <h2>اختيار سجل للمراجعة</h2><p>يُحمّل الطلب لقطة مراجعة محمية مع شرط مشتق من المحتوى، لا تنتهي صلاحيته بمرور الوقت. يتحقق الخادم من مطابقته للمحتوى الحالي عند تنفيذ الإجراء؛ إن تغيّر المحتوى، أعد تحميل المراجعة وافحصه مجددًا. يبقى الرمز في الذاكرة فقط ولا يُعرض أو يُخزّن بشكل دائم.</p>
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
    {state.target === 'village' && state.review && <VillageReviewCollections review={state.review} />}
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
  return <ReviewFields fields={[
    ['معرّف القرية', record.id], ['الاسم العربي', record.nameAr], ['الاسم الإنجليزي', record.nameEn],
    ['معرّف المحافظة', record.governorateId], ['معرّف الهيئة المحلية', record.localAuthorityId],
    ['أصل الاسم', record.nameOrigin], ['الموقع', record.locationDescription],
    ['خط العرض', record.latitude], ['خط الطول', record.longitude],
    ['الارتفاع (متر)', record.elevationM], ['المساحة (كم²)', record.areaKm2],
    ['الحالة', labels[record.status] ?? record.status], ['مؤرشف', record.archivedAt ? 'نعم' : 'لا'],
    ['تاريخ الأرشفة', record.archivedAt],
  ]} />
}

function ReviewFields({ fields }) {
  return <dl className="source-metadata canonical-metadata">
    {fields.map(([label, item]) => <div key={label}><dt>{label}</dt><dd dir="auto"><bdi>{item == null ? 'غير متاح' : item === '' ? 'نص فارغ' : String(item)}</bdi></dd></div>)}
  </dl>
}

function ReviewCollection({ title, emptyMessage, records, fields, children }) {
  return <section className="verification-panel" aria-label={title}>
    <h3>{title} (<bdi>{records.length}</bdi>)</h3>
    {children}
    {records.length === 0 ? <p>{emptyMessage}</p> : records.map(item =>
      <div className="verification-record" key={item.id ?? item.sourceId}><ReviewFields fields={fields(item)} /></div>)}
  </section>
}

function VillageReviewCollections({ review }) {
  return <>
    <ReviewCollection title="الأسماء البديلة والتاريخية" emptyMessage="لا توجد أسماء مرتبطة بهذه القرية." records={review.names}
      fields={name => [['معرّف الاسم', name.id], ['معرّف القرية', name.villageId], ['الاسم', name.name],
        ['رمز اللغة', name.languageCode], ['نوع الاسم', name.nameType], ['ملاحظات الاسم', name.notes]]} />
    <ReviewCollection title="العلاقات الجغرافية" emptyMessage="لا توجد علاقات جغرافية مرتبطة بهذه القرية." records={review.relations}
      fields={relation => [['معرّف العلاقة', relation.id], ['معرّف القرية', relation.villageId],
        ['معرّف القرية المرتبطة', relation.relatedVillageId], ['اسم المكان المرتبط', relation.relatedPlaceName],
        ['نوع العلاقة', relation.relationType], ['المسافة (كم)', relation.distanceKm]]} />
    <ReviewCollection title="المصادر المرتبطة" emptyMessage="لا توجد مصادر مرتبطة بهذه القرية." records={review.sources}
      fields={source => [['معرّف المصدر', source.sourceId], ['ملاحظة الربط', source.claimNote]]}>
      <p>تعرض اللقطة معرّفات المصادر وملاحظات الربط فقط؛ بيانات المصدر المشتركة مثل العنوان والرابط ليست ضمن شرط المراجعة.</p>
    </ReviewCollection>
  </>
}
