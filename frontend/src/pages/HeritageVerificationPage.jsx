import { useCallback, useEffect, useMemo, useState, useSyncExternalStore } from 'react'
import { useHeritageAdminService } from '../services/useHeritageAdminService.js'
import { useExplorerData } from '../services/useExplorerData.js'
import { createHeritageAdminState } from '../services/heritageAdminState.js'
import { heritageModules, heritageStatusLabels, heritageStatuses, heritageAdminError, heritageReasonValid } from '../services/heritageAdminContracts.js'
import { publicCultureTypes } from '../services/publicHeritageAdapters.js'
import { publicCultureLabels, publicSiteLabels } from '../services/publicHeritagePresentation.js'
import { toBackendId } from '../services/villageAdapters.js'
import SourceDetails from '../components/sources/SourceDetails.jsx'
import '../styles/verification.css'
import '../styles/heritage-admin.css'

export default function HeritageVerificationPage() {
  const service = useHeritageAdminService()
  return <>
    <div className="page-banner"><div className="shell"><h1>مراجعة التاريخ والتراث</h1><p>مراجعة المحتوى ومصادره قبل الاعتماد أو إعادة الفتح.</p></div></div>
    <section className="shell section heritage-admin" aria-label="مراجعة التاريخ والتراث">
      {!service?.permissions().read ? <div className="detail-panel" role="status"><h2>المراجعة غير متاحة حاليًا</h2>
        <p>تتطلب هذه الصفحة وضع API وصلاحية ADMIN مؤكدة وحديثة. لا تُرسل طلبات في الوضع التجريبي.</p>
      </div> : <HeritageWorkspace key={service.instanceKey} service={service} />}
    </section>
  </>
}

function HeritageWorkspace({ service }) {
  const store = useMemo(() => createHeritageAdminState(service), [service])
  const state = useSyncExternalStore(store.subscribe, store.getSnapshot, store.getSnapshot)
  useEffect(() => { store.start(); return () => store.dispose() }, [store])
  if (!service.permissions().read) return <div className="detail-panel" role="alert"><h2>المراجعة متوقفة</h2><p>تعذّر تأكيد صلاحية الوصول. حدّث صلاحيات الحساب أو سجّل الدخول مجددًا.</p></div>
  return <>
    <VillagePicker service={service} onSelect={store.selectVillage} />
    <HeritageAdminView state={state} store={store} />
  </>
}

function VillagePicker({ service, onSelect }) {
  const [search, setSearch] = useState(''), [draft, setDraft] = useState(''), [page, setPage] = useState(0)
  const [villageId, setVillageId] = useState(''), [invalid, setInvalid] = useState(false)
  const load = useCallback(signal => service.villages({ search, page, signal }), [service, search, page])
  const state = useExplorerData(load)
  return <section className="detail-panel source-panel" aria-label="اختيار القرية">
    <h2>اختيار القرية</h2>
    <form className="source-form" onSubmit={event => { event.preventDefault(); setPage(0); setSearch(draft) }}>
      <label>البحث في القرى النشطة<input value={draft} maxLength={180} onChange={event => setDraft(event.target.value)} /></label>
      <button className="button outline" type="submit">بحث</button>
    </form>
    {state.loading ? <p role="status">جارٍ تحميل القرى…</p> : state.error ? <div role="alert"><p>{heritageAdminError(state.error)}</p>
      <button className="button outline" type="button" onClick={state.retry}>إعادة تحميل القرى</button></div>
      : <>
        <ul className="source-list">{state.data.items.map(village => <li key={village.id}>
          <button className="button outline" type="button" onClick={() => { setVillageId(village.id); setInvalid(false); onSelect(village.id) }}>{village.name ?? 'اسم غير متاح'} — <bdi>{village.id}</bdi></button>
        </li>)}</ul>
        {state.data.empty && <p>لا توجد قرى مطابقة في هذه الصفحة.</p>}
        <nav className="pagination" aria-label="صفحات اختيار القرية">
          <button className="button outline" type="button" disabled={page === 0} onClick={() => setPage(Math.max(0, Math.min(page - 1, state.data.totalPages - 1)))}>السابق</button>
          <span>صفحة <bdi>{page + 1}</bdi></span>
          <button className="button outline" type="button" disabled={!state.data.hasNext} onClick={() => setPage(page + 1)}>التالي</button>
        </nav>
      </>}
    <form className="source-form" onSubmit={event => {
      event.preventDefault()
      try { toBackendId(villageId); setInvalid(false); onSelect(villageId) } catch { setInvalid(true) }
    }}>
      <label>معرّف القرية<input inputMode="numeric" dir="ltr" value={villageId} aria-invalid={invalid}
        onChange={event => { setVillageId(event.target.value); setInvalid(false) }} /></label>
      <p>يمكن البحث بالمعرّف عن سجلات قرية لم تعد ظاهرة في القائمة، بما فيها القرى المؤرشفة. إعادة الفتح لا تتطلب أهلية النشر.</p>
      {invalid && <p role="alert">أدخل معرّف قرية رقميًا موجبًا.</p>}
      <button className="button primary" type="submit">اختيار القرية بالمعرّف</button>
    </form>
  </section>
}

export function HeritageAdminView({ state, store }) {
  const pending = state.mutationStatus === 'pending'
  return <>
    <section className="detail-panel source-panel" aria-label="اختيار سجل التاريخ والتراث">
      <h2>اختيار السجل</h2>
      <p>القرية المختارة: <bdi>{state.villageId || 'لم تُختر قرية'}</bdi></p>
      <div className="source-form">
        <label>القسم<select value={state.module} onChange={event => store.selectModule(event.target.value)}>
          {Object.entries(heritageModules).map(([key, module]) => <option key={key} value={key}>{module.label}</option>)}
        </select></label>
        {state.module === 'culture' && <>
          <label>نوع التراث<select value={state.heritageType} onChange={event => store.filter(event.target.value, state.verificationStatus)}>
            <option value="">جميع الأنواع</option>{publicCultureTypes.map(type => <option key={type} value={type}>{publicCultureLabels[type]}</option>)}
          </select></label>
          <label>حالة السجل<select value={state.verificationStatus} onChange={event => store.filter(state.heritageType, event.target.value)}>
            <option value="">جميع الحالات</option>{heritageStatuses.map(status => <option key={status} value={status}>{heritageStatusLabels[status]}</option>)}
          </select></label>
        </>}
      </div>
      <button className="button outline" type="button" disabled={!state.villageId || state.listStatus === 'loading' || pending} onClick={store.reloadList}>تحديث قائمة السجلات</button>
      {state.listStatus === 'loading' && <p role="status">جارٍ تحميل السجلات…</p>}
      {state.listError && <div role="alert"><p>{state.success ? 'تمت العملية، لكن تعذّر تحديث قائمة السجلات.' : heritageAdminError(state.listError)}</p>
        <button className="button outline" type="button" onClick={store.reloadList}>إعادة تحميل القائمة</button></div>}
      {state.listStatus === 'ready' && state.records.items.length === 0 && <p>لا توجد سجلات في هذه الصفحة وفق المرشحات الحالية.</p>}
      {state.villageId && <div className="source-form"><label>السجل<select value={state.selectedId}
        disabled={state.listStatus !== 'ready'} onChange={event => store.selectRecord(event.target.value)}>
        <option value="">اختر سجلًا موجودًا</option>
        {state.selectedId && !state.records?.items.some(record => String(record.id) === state.selectedId)
          && <option value={state.selectedId}>السجل المختار: {state.selectedId}</option>}
        {state.records?.items.map(record => <option key={record.id} value={String(record.id)}>
          {record.id} — {record.title ?? record.name ?? 'نبذة تاريخية'} — {heritageStatusLabels[record.verificationStatus]}
        </option>)}
      </select></label>
        <button className="button primary" type="button" disabled={!state.selectedId || state.reviewStatus === 'loading' || pending} onClick={store.review}>مراجعة السجل</button>
      </div>}
      {state.records && <nav className="pagination" aria-label="صفحات سجلات التاريخ والتراث">
        <button className="button outline" type="button" disabled={state.page === 0} onClick={() => store.page(Math.max(0, Math.min(state.page - 1, state.records.totalPages - 1)))}>السابق</button>
        <span>صفحة <bdi>{state.page + 1}</bdi> — عدد السجلات: <bdi>{state.records.totalElements}</bdi></span>
        <button className="button outline" type="button" disabled={state.page + 1 >= state.records.totalPages} onClick={() => store.page(state.page + 1)}>التالي</button>
      </nav>}
    </section>
    <HeritageReviewView state={state} store={store} />
  </>
}

const fieldLabels = { overview: 'النبذة التاريخية', title: 'العنوان', description: 'الوصف', eventDate: 'التاريخ الدقيق',
  yearFrom: 'سنة البداية', yearTo: 'سنة النهاية', datePrecision: 'دقة التاريخ', name: 'الاسم', siteType: 'نوع الموقع',
  heritageType: 'نوع التراث', latitude: 'خط العرض', longitude: 'خط الطول', conditionNotes: 'ملاحظات الحالة',
  updatedAt: 'آخر تحديث', createdAt: 'تاريخ الإنشاء' }
const precisionLabels = { EXACT: 'تاريخ دقيق', YEAR: 'سنة', PERIOD: 'فترة', UNKNOWN: 'غير معروف' }

export function HeritageReviewView({ state, store }) {
  const record = state.record, pending = state.mutationStatus === 'pending'
  const action = record?.verificationStatus === 'DRAFT' ? 'verify' : 'reopen'
  const sourcesReady = state.sourcesStatus === 'ready' && record?.sourceIds.length > 0
    && record.sourceIds.every(id => id > 0 && state.sources.some(source => source.backendId === id))
  const canSubmit = !pending && state.reviewStatus === 'ready' && Boolean(state.review) && state.confirmed
    && (action === 'verify' ? sourcesReady : heritageReasonValid(state.reason))
  return <section className="detail-panel source-panel" aria-label="المحتوى قيد المراجعة" aria-busy={state.reviewStatus === 'loading' || pending}>
    <h2>مراجعة السجل</h2>
    <p className="verification-notice">تغيير الاختيار أو مغادرة الصفحة لا يعني إلغاء عملية أُرسلت إلى الخادم. لا يُعرض رمز المراجعة ولا يُحفظ خارج هذه الجلسة.</p>
    {state.reviewStatus === 'idle' && <p>اختر قرية وقسمًا وسجلًا، ثم اطلب مراجعة السجل.</p>}
    {state.reviewStatus === 'loading' && <p role="status">جارٍ تحميل محتوى المراجعة…</p>}
    {state.reviewError && <p className="verification-error" role="alert">{heritageAdminError(state.reviewError)}</p>}
    {state.reviewStatus === 'required' && <p className="verification-notice">يلزم طلب مراجعة جديد وفحص المحتوى وتأكيده قبل أي إجراء آخر.</p>}
    {state.mutationError && <p className="verification-error" role="alert">{heritageAdminError(state.mutationError, true)}</p>}
    {state.success && <p role="status">{state.success === 'verify' ? 'تم اعتماد السجل. ظهوره العام يتطلب أيضًا أهلية القرية للنشر.' : 'أُعيد فتح السجل للتعديل وأصبحت حالته مسودة.'}</p>}
    {record && <>
      <p>معرّف السجل: <bdi>{record.id}</bdi> — القرية: <bdi>{record.villageId}</bdi></p>
      <p>الحالة الحالية: <strong>{heritageStatusLabels[record.verificationStatus]}</strong></p>
      <dl className="source-metadata">{heritageModules[state.module].fields.filter(field => Object.hasOwn(fieldLabels, field)).map(field =>
        <div key={field}><dt>{fieldLabels[field]}</dt><dd dir="auto">{record[field] === null ? 'غير متاح' : record[field] === '' ? 'نص فارغ'
          : field === 'siteType' ? publicSiteLabels[record[field]] : field === 'heritageType' ? publicCultureLabels[record[field]]
            : field === 'datePrecision' ? precisionLabels[record[field]] : record[field]}</dd></div>)}</dl>
      <section aria-label="المصادر المرتبطة"><h3>المصادر المرتبطة</h3>
        <p>وجود مصدر مرتبط لا يثبت موثوقيته. افحص بياناته ومدى دعمه للمحتوى قبل الاعتماد.</p>
        <p>معرّفات المصادر المحفوظة: <bdi>{record.sourceIds.length ? record.sourceIds.join('، ') : 'لا توجد مصادر مرتبطة'}</bdi></p>
        {state.sourcesStatus === 'loading' && <p role="status">جارٍ تحميل معلومات المصادر…</p>}
        {state.sourcesError && <div role="alert"><p>{heritageAdminError(state.sourcesError)}</p><button className="button outline" type="button" onClick={store.reloadSources}>إعادة تحميل المصادر</button></div>}
        {state.sourcesStatus === 'ready' && <>
          {record.sourceIds.some(id => id <= 0 || !state.sources.some(source => source.backendId === id)) && <p className="verification-error">بعض مراجع المصادر غير صالحة أو غير موجودة. يمكن إعادة فتح السجل لإصلاحها.</p>}
          {state.sources.map(source => <SourceDetails key={source.id} source={source} />)}
        </>}
      </section>
      <form className="source-form verification-form" onSubmit={event => { event.preventDefault(); store.submit(action) }}>
        <fieldset disabled={pending || state.reviewStatus !== 'ready' || !state.review}>
          <legend>{action === 'verify' ? 'اعتماد السجل' : 'إعادة فتح للتعديل'}</legend>
          {action === 'reopen' && <>
            <p>إعادة الفتح تسحب أهلية السجل المعتمد للنشر، وتعيده إلى مسودة تحتاج اعتمادًا جديدًا. لا تغيّر حالة القرية.</p>
            <label>سبب إعادة الفتح<textarea required rows={3} value={state.reason} onChange={event => store.setReason(event.target.value)} /></label>
          </>}
          {action === 'verify' && !sourcesReady && <p>يلزم تحميل معلومات جميع المصادر المرتبطة الصالحة قبل الاعتماد.</p>}
          <label className="heritage-confirm"><input type="checkbox" checked={state.confirmed} disabled={action === 'verify' && !sourcesReady} onChange={event => store.confirm(event.target.checked)} />
            {action === 'verify' ? 'راجعت المحتوى والمصادر المعروضة وأؤكد اعتماد هذا السجل.' : 'راجعت السجل والسبب وأؤكد إعادة فتحه وسحب أهلية اعتماده.'}</label>
          <button className="button primary" type="submit" disabled={!canSubmit}>{pending ? 'جارٍ تنفيذ العملية…' : action === 'verify' ? 'اعتماد السجل' : 'إعادة فتح للتعديل'}</button>
        </fieldset>
      </form>
    </>}
  </section>
}
