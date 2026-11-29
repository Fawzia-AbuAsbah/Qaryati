import { useEffect, useMemo, useSyncExternalStore } from 'react'
import PageState from './PageState.jsx'
import { publicHeritageService } from '../services/publicHeritageService.js'
import { createPublicHeritageState } from '../services/publicHeritageState.js'
import { publicHeritageSections, publicSiteLabels, publicCultureLabels, formatPublicHistoricalDate,
  publicHeritageErrorMessage } from '../services/publicHeritagePresentation.js'

function PublicHeritageSection({ villageId, section, service }) {
  const store = useMemo(() => createPublicHeritageState(service, villageId, section.key), [service, villageId, section.key])
  const state = useSyncExternalStore(store.subscribe, store.getSnapshot, store.getSnapshot)
  useEffect(() => { store.load(); return () => store.dispose() }, [store])
  return <PublicHeritageView section={section} state={state} onRetry={store.retry} onPage={store.goToPage} />
}

export default function PublicHeritageSections({ villageId, service = publicHeritageService }) {
  return publicHeritageSections.filter(section => service.supports(section.key)).map(section =>
    <PublicHeritageSection key={`${villageId}:${section.key}`} villageId={villageId} section={section} service={service} />)
}

export function PublicHeritageView({ section, state, onRetry, onPage }) {
  const loading = state.status === 'loading', singleton = section.key === 'historicalOverview'
  const data = state.data
  return <section className="detail-panel public-heritage" aria-label={section.title} aria-busy={loading}>
    <h2>{section.title}</h2>
    {loading ? <p role="status">جارٍ تحميل {section.title}…</p>
      : state.error ? <PageState error={state.error} retry={onRetry} message={publicHeritageErrorMessage(state.error)} />
        : singleton ? data.overview === null ? <p>لا تتوفر نبذة تاريخية معتمدة حاليًا.</p>
          : <div className="heritage-record"><p>{data.overview}</p></div>
          : <>
            {data.empty ? <p>{data.totalElements === 0 ? 'لا تتوفر سجلات عامة لهذا القسم حاليًا.' : 'لا توجد سجلات في هذه الصفحة.'}</p>
              : data.items.map((record, index) => <article className="heritage-record" key={index}>
                {/* Position is a React reconciliation key only, never an invented record identity. */}
                <h3>{section.key === 'historicalEvents' ? record.title : record.name}</h3>
                {section.key === 'historicalEvents' ? <p><bdi>{formatPublicHistoricalDate(record)}</bdi></p>
                  : <p>{section.key === 'heritageSites' ? publicSiteLabels[record.siteType] : publicCultureLabels[record.heritageType]}</p>}
                {record.description !== null && <p>{record.description}</p>}
              </article>)}
            {(data.totalPages > 1 || data.page > 0) && <nav className="pagination" aria-label={`صفحات ${section.title}`}>
              {data.page >= data.totalPages ? <>
                <span>هذه الصفحة خارج النطاق المتاح.</span>
                <button className="button outline" type="button" onClick={() => onPage(0)}>العودة إلى الصفحة الأولى</button>
              </> : <>
                <button className="button outline" type="button" disabled={data.page === 0} onClick={() => onPage(data.page - 1)}>السابق</button>
                <span>صفحة <bdi>{data.page + 1}</bdi> من <bdi>{data.totalPages}</bdi></span>
                <button className="button outline" type="button" disabled={data.page + 1 >= data.totalPages} onClick={() => onPage(data.page + 1)}>التالي</button>
              </>}
            </nav>}
          </>}
  </section>
}
