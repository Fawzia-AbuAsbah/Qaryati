import assert from 'node:assert/strict'
import test from 'node:test'
import { fileURLToPath } from 'node:url'
import { createElement } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { createServer } from 'vite'
import react from '@vitejs/plugin-react'
import { admin, review, token } from './canonicalVerificationTestSupport.js'

const graphs = []
async function graph(mode) {
  const server = await createServer({ root: fileURLToPath(new URL('../../', import.meta.url)), configFile: false, envDir: false,
    cacheDir: `node_modules/.vite-canonical-verification-${mode}`, logLevel: 'silent', plugins: [react()],
    define: { 'import.meta.env.VITE_VILLAGE_EXPLORER_MODE': JSON.stringify(mode) },
    server: { middlewareMode: true, hmr: false, watch: null }, optimizeDeps: { noDiscovery: true, include: [] } })
  graphs.push(server)
  const [page, guard, auth, navbar, contracts] = await Promise.all([
    server.ssrLoadModule('/src/pages/CanonicalVerificationPage.jsx'), server.ssrLoadModule('/src/auth/RequireAuth.jsx'),
    server.ssrLoadModule('/src/auth/authContext.js'), server.ssrLoadModule('/src/components/Navbar.jsx'),
    server.ssrLoadModule('/src/services/canonicalVerificationContracts.js')])
  return { Page: page.default, CanonicalReview: page.CanonicalReview, RequireAuth: guard.RequireAuth, AuthContext: auth.AuthContext,
    Navbar: navbar.default, adaptCanonicalReview: contracts.adaptCanonicalReview }
}

let api, mock
test.before(async () => { api = await graph('api'); mock = await graph('mock') })
test.after(async () => { await Promise.all(graphs.map(server => server.close())) })

function route(graph, session, Component = graph.Page) {
  const value = { ...session, getSnapshot: () => session, request() { assert.fail('SSR must not issue protected requests') } }
  return renderToStaticMarkup(createElement(graph.AuthContext.Provider, { value }, createElement(MemoryRouter, { initialEntries: ['/canonical-verification'] },
    createElement(Routes, null, createElement(Route, { path: '*', element: createElement(graph.RequireAuth, { requiredRoles: ['ADMIN'] }, createElement(Component)) }))))
  )
}

for (const roles of [[], ['VIEWER'], ['EDITOR'], ['ADMIN']]) test(`route and navigation allow only API ADMIN: ${roles.join('/') || 'none'}`, () => {
  const session = { ...admin(), user: { username: 'member', roles, rolesVerified: true } }
  assert.equal(route(api, session).includes('اختيار سجل للمراجعة'), roles.includes('ADMIN'))
  assert.equal(route(api, session, api.Navbar).includes('href="/canonical-verification"'), roles.includes('ADMIN'))
})

test('Mock Mode renders an unavailable notice and never links the canonical mutation workspace', () => {
  assert.equal(route(mock, admin()).includes('المراجعة غير متاحة حاليًا'), true)
  assert.equal(route(mock, admin(), mock.Navbar).includes('href="/canonical-verification"'), false)
})

test('review rendering displays approved fields and controls without leaking a review token', () => {
  const envelope = api.adaptCanonicalReview(review('population'), 'population')
  const state = { target: 'population', recordId: '9', reviewStatus: 'ready', review: envelope, record: envelope.record,
    reviewError: null, mutationStatus: 'idle', mutationError: null, confirmed: false, reason: '', success: null }
  const store = { reload() {}, submit() {}, setReason() {}, confirm() {} }
  const html = renderToStaticMarkup(createElement(api.CanonicalReview, { state, store }))
  assert.match(html, /عدد السكان/); assert.match(html, /اعتماد السجل/)
  assert.equal(html.includes(token), false); assert.equal(html.includes('reviewToken'), false)
  assert.match(html, /disabled=""/)
})

test('loading state is explicit without performing a request during server rendering', () => {
  const calls = []; const store = { reload: () => calls.push('reload'), submit() {}, setReason() {}, confirm() {} }
  const state = { target: 'village', recordId: '7', reviewStatus: 'loading', review: null, record: null, reviewError: null,
    mutationStatus: 'idle', mutationError: null, confirmed: false, reason: '', success: null }
  const html = renderToStaticMarkup(createElement(api.CanonicalReview, { state, store }))
  assert.match(html, /جارٍ تحميل لقطة المراجعة/); assert.equal(calls.length, 0)
})

function villageEnvelope(status = 'DRAFT') {
  const dto = review('village', status)
  Object.assign(dto.village, {
    governorateId: 23, localAuthorityId: 45, nameAr: 'قرية المراجعة الكاملة', nameEn: 'Complete Review Village',
    nameOrigin: 'أصل الاسم في السطر الأول\nوتفصيل في السطر الثاني', locationDescription: 'وصف الموقع الكامل',
    latitude: 0, longitude: 0, elevationM: -12345.67, areaKm2: 12345678.901,
    createdAt: '2026-11-29T09:10:11Z', updatedAt: '2026-11-30T10:11:12Z',
    archivedAt: status === 'VERIFIED' ? '2026-12-01T11:12:13Z' : null,
  })
  dto.names = [
    { id: 101, villageId: 7, name: 'الاسم التاريخي الأول', languageCode: 'ar', nameType: 'HISTORICAL', notes: 'ملاحظة الاسم\nبالسطر الثاني' },
    { id: 102, villageId: 7, name: 'Former village name', languageCode: 'en', nameType: 'FORMER', notes: null },
  ]
  dto.relations = [
    { id: 201, villageId: 7, relatedVillageId: 901, relatedPlaceName: null, relationType: 'ADJACENT', distanceKm: 0 },
    { id: 202, villageId: 7, relatedVillageId: null, relatedPlaceName: 'المكان المرتبط الثاني', relationType: 'OTHER', distanceKm: 98765.43 },
  ]
  dto.sources = [{ sourceId: 301, claimNote: '' }, { sourceId: 302, claimNote: 'ملاحظة مصدر\nمرتبطة بالمراجعة' }]
  return dto
}

function renderVillage(dto = villageEnvelope(), patch = {}) {
  const envelope = api.adaptCanonicalReview(dto, 'village')
  const state = { target: 'village', recordId: envelope.record.id, reviewStatus: 'ready', review: envelope, record: envelope.record,
    reviewError: null, mutationStatus: 'idle', mutationError: null, confirmed: false, reason: '', success: null, ...patch }
  const calls = []
  const store = Object.fromEntries(['reload', 'submit', 'setReason', 'confirm'].map(method => [method, (...args) => calls.push([method, ...args])]))
  const html = renderToStaticMarkup(createElement(api.CanonicalReview, { state, store }))
  assert.deepEqual(calls, [], 'Rendering a review must not invoke store actions')
  assert.equal(html.includes(token), false)
  assert.equal(html.includes('reviewToken'), false)
  return html
}

function escapeHtml(value) {
  return String(value).replaceAll('&', '&amp;').replaceAll('<', '&lt;').replaceAll('>', '&gt;')
    .replaceAll('"', '&quot;').replaceAll("'", '&#x27;')
}

function escapePattern(value) { return value.replace(/[.*+?^${}()|[\]\\]/g, '\\$&') }

function fieldTexts(html, label) {
  const pattern = new RegExp(`<dt>${escapePattern(escapeHtml(label))}</dt><dd[^>]*>([\\s\\S]*?)</dd>`, 'g')
  return [...html.matchAll(pattern)].map(match => match[1].replace(/<[^>]*>/g, ''))
}

function expectField(html, label, values) {
  assert.deepEqual(fieldTexts(html, label), values.map(escapeHtml), `Displayed field: ${label}`)
}

function collection(html, title, count) {
  const start = html.indexOf(`aria-label="${title}"`)
  assert.notEqual(start, -1, `Missing review collection: ${title}`)
  const end = html.indexOf('</section>', start)
  assert.notEqual(end, -1)
  const section = html.slice(start, end)
  assert.match(section, new RegExp(`<h3>${escapePattern(title)} \\(<bdi>${count}</bdi>\\)</h3>`))
  return section
}

for (const status of ['DRAFT', 'VERIFIED']) test(`${status}: actual Village review displays its complete snapshot and each association without fetching`, () => {
  const dto = villageEnvelope(status), html = renderVillage(dto)
  const names = collection(html, 'الأسماء البديلة والتاريخية', 2)
  const relations = collection(html, 'العلاقات الجغرافية', 2)
  const sources = collection(html, 'المصادر المرتبطة', 2)
  const base = html.slice(0, html.indexOf('aria-label="الأسماء البديلة والتاريخية"'))
  for (const [label, expected] of [
    ['معرّف القرية', 7], ['الاسم العربي', dto.village.nameAr], ['الاسم الإنجليزي', dto.village.nameEn],
    ['أصل الاسم', dto.village.nameOrigin], ['معرّف المحافظة', 23], ['معرّف الهيئة المحلية', 45], ['الموقع', dto.village.locationDescription],
    ['خط العرض', 0], ['خط الطول', 0], ['الارتفاع (متر)', -12345.67], ['المساحة (كم²)', 12345678.901],
    ['الحالة', status === 'DRAFT' ? 'مسودة' : 'معتمد'], ['مؤرشف', status === 'DRAFT' ? 'لا' : 'نعم'],
    ['تاريخ الأرشفة', dto.village.archivedAt ?? 'غير متاح'],
  ]) expectField(base, label, [expected])
  expectField(names, 'معرّف الاسم', [101, 102]); expectField(names, 'معرّف القرية', [7, 7])
  expectField(names, 'الاسم', dto.names.map(item => item.name)); expectField(names, 'رمز اللغة', ['ar', 'en'])
  expectField(names, 'نوع الاسم', ['HISTORICAL', 'FORMER'])
  expectField(names, 'ملاحظات الاسم', [dto.names[0].notes, 'غير متاح'])
  expectField(relations, 'معرّف العلاقة', [201, 202]); expectField(relations, 'معرّف القرية', [7, 7])
  expectField(relations, 'معرّف القرية المرتبطة', [901, 'غير متاح'])
  expectField(relations, 'اسم المكان المرتبط', ['غير متاح', dto.relations[1].relatedPlaceName])
  expectField(relations, 'نوع العلاقة', ['ADJACENT', 'OTHER']); expectField(relations, 'المسافة (كم)', [0, 98765.43])
  expectField(sources, 'معرّف المصدر', [301, 302]); expectField(sources, 'ملاحظة الربط', ['نص فارغ', dto.sources[1].claimNote])
  assert.match(html, status === 'DRAFT' ? /اعتماد السجل/ : /سبب إعادة الفتح/)
  assert.equal(html.includes('href='), false, 'Snapshot references must not invent source or relation links')
})

test('actual Village review distinguishes absent text, empty text and numeric zero', () => {
  const dto = villageEnvelope()
  Object.assign(dto.village, { nameEn: '', nameOrigin: null, elevationM: 0, areaKm2: 0, localAuthorityId: null })
  dto.names[0].notes = ''; dto.names[1].notes = null
  dto.relations[1].relatedPlaceName = ''; dto.relations[1].distanceKm = null
  dto.sources[0].claimNote = null; dto.sources[1].claimNote = ''
  const html = renderVillage(dto)
  expectField(html, 'الاسم الإنجليزي', ['نص فارغ']); expectField(html, 'أصل الاسم', ['غير متاح'])
  expectField(html, 'معرّف الهيئة المحلية', ['غير متاح']); expectField(html, 'الارتفاع (متر)', [0]); expectField(html, 'المساحة (كم²)', [0])
  expectField(html, 'ملاحظات الاسم', ['نص فارغ', 'غير متاح']); expectField(html, 'المسافة (كم)', [0, 'غير متاح'])
  expectField(html, 'اسم المكان المرتبط', ['غير متاح', 'نص فارغ'])
  expectField(html, 'ملاحظة الربط', ['غير متاح', 'نص فارغ'])
})

test('actual Village review escapes untrusted multiline fields in every newly visible association', () => {
  const dto = villageEnvelope(), attack = '<img src=x onerror=alert(1)><script>unsafe</script> & "quoted"\nسطر ثانٍ'
  dto.village.nameOrigin = attack; dto.names[0].name = attack; dto.names[0].notes = attack
  dto.relations[1].relatedPlaceName = attack; dto.sources[1].claimNote = attack
  const html = renderVillage(dto)
  for (const label of ['أصل الاسم', 'الاسم', 'ملاحظات الاسم', 'اسم المكان المرتبط', 'ملاحظة الربط']) {
    assert.equal(fieldTexts(html, label).includes(escapeHtml(attack)), true, `Escaped multiline field: ${label}`)
  }
  assert.equal(html.includes('<img'), false); assert.equal(html.includes('<script'), false)
  assert.match(html, /&lt;script&gt;unsafe&lt;\/script&gt;/)
})

test('empty review collections show explicit zero counts and empty states without fabricating records', () => {
  const html = renderVillage(review('village'))
  for (const [title, message] of [
    ['الأسماء البديلة والتاريخية', 'لا توجد أسماء مرتبطة بهذه القرية.'],
    ['العلاقات الجغرافية', 'لا توجد علاقات جغرافية مرتبطة بهذه القرية.'],
    ['المصادر المرتبطة', 'لا توجد مصادر مرتبطة بهذه القرية.'],
  ]) assert.equal(collection(html, title, 0).includes(message), true)
})

test('missing or null collection data is rejected before rendering a ready review', () => {
  for (const field of ['names', 'relations', 'sources']) {
    for (const absent of [undefined, null]) {
      const dto = review('village')
      if (absent === undefined) delete dto[field]
      else dto[field] = absent
      assert.throws(() => api.adaptCanonicalReview(dto, 'village'), TypeError)
    }
  }
  const html = renderVillage(villageEnvelope(), { review: null, record: null, reviewStatus: 'required' })
  assert.match(html, /يلزم طلب مراجعة جديدة/)
  for (const title of ['الأسماء البديلة والتاريخية', 'العلاقات الجغرافية', 'المصادر المرتبطة']) {
    assert.equal(html.includes(`aria-label="${title}"`), false)
  }
})

test('actual selector describes a content precondition retained only in memory without implying time expiry', () => {
  const html = route(api, admin())
  assert.match(html, /شرط مشتق من المحتوى/); assert.match(html, /لا تنتهي صلاحيته بمرور الوقت/)
  assert.match(html, /الذاكرة/)
  assert.equal(html.includes('قصير العمر'), false); assert.equal(html.includes('لا يُحفظ في الواجهة'), false)
  assert.equal(html.includes(token), false); assert.equal(html.includes('reviewToken'), false)
})
