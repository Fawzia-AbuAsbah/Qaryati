import { useCallback, useState } from 'react'
import PageState from './PageState.jsx'
import { villageDetailsService } from '../services/villageDetailsService.js'
import { useExplorerData } from '../services/useExplorerData.js'

export function PublicPopulationView({ state, onPage }) {
  if (state.loading || !state.data?.items && !state.error) return <section className="detail-panel" aria-label="بيانات السكان العامة" aria-busy="true"><h2>السكان</h2><p role="status">جارٍ تحميل بيانات السكان…</p></section>
  if (state.error) return <section className="detail-panel" aria-label="بيانات السكان العامة"><h2>السكان</h2><PageState {...state} message="تعذّر تحميل بيانات السكان العامة." /></section>
  const page = state.data
  return <section className="detail-panel" aria-label="بيانات السكان العامة">
    <h2>السكان</h2>
    {page.empty ? <p>لا تتوفر سجلات سكان عامة مطابقة.</p> : <>
      <table className="population-table"><caption className="sr-only">بيانات السكان العامة</caption><thead><tr><th>السنة</th><th>التاريخ المرجعي</th><th>عدد السكان</th></tr></thead>
        <tbody>{page.items.map((record, index) => <tr key={`${record.referenceYear}-${record.referenceDate ?? 'none'}-${index}`}><td><bdi>{record.referenceYear}</bdi></td><td><bdi>{record.referenceDate ?? 'غير متاح'}</bdi></td><td><bdi>{record.populationCount}</bdi></td></tr>)}</tbody>
      </table>
      {page.totalPages > 1 && <nav className="pagination" aria-label="صفحات بيانات السكان العامة"><button className="button outline" type="button" disabled={page.page === 0} onClick={() => onPage(page.page - 1)}>السابق</button><span>صفحة <bdi>{page.page + 1}</bdi> من <bdi>{page.totalPages}</bdi></span><button className="button outline" type="button" disabled={page.page + 1 >= page.totalPages} onClick={() => onPage(page.page + 1)}>التالي</button></nav>}
    </>}
  </section>
}

export default function PublicPopulationSection({ villageId }) {
  const [page, setPage] = useState(0)
  const load = useCallback(signal => villageDetailsService.getPublicPopulation(villageId, { page, size: 20, signal }), [villageId, page])
  const state = useExplorerData(load)
  return <PublicPopulationView state={state} onPage={setPage} />
}
