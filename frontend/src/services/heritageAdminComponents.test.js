import assert from 'node:assert/strict'
import test from 'node:test'
import { fileURLToPath } from 'node:url'
import { createElement } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { MemoryRouter, Routes, Route } from 'react-router-dom'
import { createServer } from 'vite'
import react from '@vitejs/plugin-react'
import { admin, record, envelope, modules, source, token } from './heritageAdminTestSupport.js'

// Actual JSX and route guards via isolated Vite SSR graphs, with no listener or
// backend. SSR does not run effects. Stores/Fetch/session behavior have separate tests.
const graphs = []
let api, mock
async function graph(mode) {
  const server = await createServer({
    root: fileURLToPath(new URL('../../', import.meta.url)), configFile: false, envDir: false,
    cacheDir: `node_modules/.vite-heritage-admin-${mode}`, logLevel: 'silent', plugins: [react()],
    define: { 'import.meta.env.VITE_VILLAGE_EXPLORER_MODE': JSON.stringify(mode) },
    server: { middlewareMode: true, hmr: false, watch: null }, optimizeDeps: { noDiscovery: true, include: [] },
  })
  graphs.push(server)
  const [page, guard, auth, navbar] = await Promise.all([
    server.ssrLoadModule('/src/pages/HeritageVerificationPage.jsx'), server.ssrLoadModule('/src/auth/RequireAuth.jsx'),
    server.ssrLoadModule('/src/auth/authContext.js'), server.ssrLoadModule('/src/components/Navbar.jsx'),
  ])
  return { ...page, RequireAuth: guard.RequireAuth, AuthContext: auth.AuthContext, Navbar: navbar.default }
}
test.before(async () => { api = await graph('api'); mock = await graph('mock') })
test.after(async () => { await Promise.all(graphs.map(server => server.close())) })
function render(Component, props = {}) { return renderToStaticMarkup(createElement(Component, props)) }
function route(graph, session = admin(), Component = graph.default) {
  const value = { ...session, getSnapshot: () => session, request() { assert.fail('SSR must not send protected requests') } }
  return renderToStaticMarkup(createElement(graph.AuthContext.Provider, { value },
    createElement(MemoryRouter, { initialEntries: ['/heritage-verification'] },
      createElement(Routes, null, createElement(Route, { path: '*', element:
        createElement(graph.RequireAuth, { requiredRoles: ['ADMIN'] }, createElement(Component)) }))))
  )
}
function state(module = 'events', status = 'DRAFT', patch = {}) {
  return { villageId: '42', module, page: 0, heritageType: '', verificationStatus: '', listStatus: 'ready',
    records: { items: [record(module, status)], page: 0, size: 20, totalElements: 1, totalPages: 1 }, listError: null,
    selectedId: '3', reviewStatus: 'ready', review: envelope(module, status), record: record(module, status), reviewError: null,
    sourcesStatus: 'ready', sources: [source], sourcesError: null, mutationStatus: 'idle', mutationError: null,
    confirmed: false, reason: '', success: null, ...patch }
}
const store = { selectModule() {}, filter() {}, selectRecord() {}, review() {}, page() {}, reloadList() {}, reloadSources() {},
  confirm() {}, setReason() {}, submit() {} }
for (const roles of [[], ['VIEWER'], ['EDITOR'], ['ADMIN'], ['VIEWER', 'ADMIN']]) {
  test(`actual direct-route guard and navigation enforce ${roles.join('/') || 'no roles'} access`, () => {
    const session = { ...admin(), user: { username: 'ADMIN', roles, rolesVerified: true } }
    const html = route(api, session)
    assert.equal(html.includes('اختيار القرية'), roles.includes('ADMIN'))
    const nav = route(api, session, api.Navbar)
    assert.equal(nav.includes('href="/heritage-verification"'), roles.includes('ADMIN'))
  })
}
for (const patch of [{ status: 'anonymous', user: null }, { checking: true }, { rolesStale: true }, { expiresAt: 1 },
  { user: { username: 'ADMIN', roles: ['ADMIN'], rolesVerified: false } }]) {
  test(`actual route fails closed for ${Object.keys(patch)} without constructing a review workspace`, () => {
    const html = route(api, { ...admin(), ...patch })
    assert.equal(html.includes('اختيار القرية'), false)
    assert.equal(html.includes('المحتوى قيد المراجعة'), false)
  })
}
test('mock ADMIN sees no new navigation and direct navigation shows unavailable, never simulated mutation controls', () => {
  assert.equal(route(mock).includes('المراجعة غير متاحة'), true)
  assert.equal(route(mock, admin(), mock.Navbar).includes('href="/heritage-verification"'), false)
})
for (const module of modules) {
  test(`${module}: actual review displays full editable protected content and sources without exposing the token`, () => {
    const data = state(module, 'DRAFT', module === 'culture' ? { record: { ...record('culture'), description: '' } } : {})
    const html = render(api.HeritageAdminView, { state: data, store })
    assert.match(html, /مسودة/); assert.match(html, /مراجعة السجل/); assert.match(html, /اعتماد السجل/)
    assert.match(html, /مصدر تجريبي للاختبار/); assert.match(html, /وجود مصدر مرتبط لا يثبت موثوقيته/)
    assert.equal(html.includes(token), false)
    assert.equal(html.includes('reviewToken'), false)
    if (module === 'sites') { assert.match(html, /31.25/); assert.match(html, /ملاحظات خاصة للمراجعة/) }
    if (module === 'events') assert.match(html, /الوصف الكامل/)
    if (module === 'culture') assert.match(html, /نص فارغ/)
    assert.match(html, /type="checkbox"/)
  })
}
function nodes(node, type, found = []) {
  if (!node || typeof node !== 'object') return found
  if (Array.isArray(node)) { node.forEach(child => nodes(child, type, found)); return found }
  if (node.type === type) found.push(node)
  nodes(node.props?.children, type, found)
  return found
}
test('actual confirmation, reason and submit callbacks are accessible, explicit and bound to their displayed action', () => {
  const calls = [], actions = { ...store, confirm: value => calls.push(['confirm', value]),
    setReason: value => calls.push(['reason', value]), submit: value => calls.push(['submit', value]) }
  const data = state('events', 'VERIFIED', { confirmed: true, reason: 'تصحيح' })
  let tree = api.HeritageReviewView({ state: data, store: actions })
  const reason = nodes(tree, 'textarea')[0]
  assert.equal(reason.props.required, true); assert.equal(reason.props.maxLength, undefined)
  reason.props.onChange({ target: { value: 'سبب جديد' } })
  nodes(tree, 'input')[0].props.onChange({ target: { checked: true } })
  nodes(tree, 'form')[0].props.onSubmit({ preventDefault() {} })
  assert.deepEqual(calls, [['reason', 'سبب جديد'], ['confirm', true], ['submit', 'reopen']])
  for (const patch of [{ confirmed: false }, { reason: '  ' }, { review: null }, { mutationStatus: 'pending' }]) {
    tree = api.HeritageReviewView({ state: { ...data, ...patch }, store })
    assert.equal(nodes(tree, 'button').at(-1).props.disabled, true)
  }
  const html = render(api.HeritageReviewView, { state: data, store })
  assert.match(html, /سبب إعادة الفتح/); assert.match(html, /تسحب أهلية السجل المعتمد للنشر/)
})
test('all non-draft statuses offer only reopen; approval requires a ready source list and confirmation', () => {
  for (const status of ['VERIFIED', 'UNDER_REVIEW', 'REJECTED', 'DISPUTED']) {
    const html = render(api.HeritageReviewView, { state: state('events', status), store })
    assert.match(html, /إعادة فتح للتعديل/); assert.match(html, /سبب إعادة الفتح/)
    assert.equal(html.includes('>اعتماد السجل<'), false)
  }
  for (const patch of [{ confirmed: false }, { sourcesStatus: 'loading' }, { sources: [] }, { reviewStatus: 'required', review: null }]) {
    const tree = api.HeritageReviewView({ state: state('events', 'DRAFT', { confirmed: true, ...patch }), store })
    assert.equal(nodes(tree, 'button').at(-1).props.disabled, true)
  }
})
test('editorial content, source citations and URLs are escaped text with no unsafe HTML or link execution', () => {
  const attack = '<img src=x onerror=alert(1)><script>private</script>'
  const data = state('events', 'DRAFT', { record: { ...record('events'), title: attack, description: attack },
    sources: [{ ...source, title: attack, citation: attack }] })
  const html = render(api.HeritageReviewView, { state: data, store })
  assert.match(html, /&lt;script&gt;/); assert.equal(html.includes('<script>'), false); assert.equal(html.includes('<img'), false)
  assert.equal(html.includes('href="https://example.test/reference"'), false) // Existing SourceDetails presents URLs as text.
})
test('loading, errors, uncertain mutation outcomes and refresh failures are distinct and redact backend details', () => {
  const loading = render(api.HeritageReviewView, { state: state('events', 'DRAFT', { record: null, reviewStatus: 'loading' }), store })
  assert.match(loading, /aria-busy="true"/); assert.match(loading, /جارٍ تحميل محتوى المراجعة/)
  const ambiguous = render(api.HeritageReviewView, { state: state('events', 'DRAFT', { reviewStatus: 'required', review: null,
    mutationError: new TypeError('private source token stack') }), store })
  assert.match(ambiguous, /قد تكون قد اكتملت/); assert.match(ambiguous, /يلزم طلب مراجعة جديد/)
  assert.equal(ambiguous.includes('private source token stack'), false)
  const success = render(api.HeritageAdminView, { state: state('events', 'VERIFIED', { success: 'verify', review: null,
    reviewStatus: 'required', listStatus: 'error', listError: { status: 503 } }), store })
  assert.match(success, /تم اعتماد السجل/); assert.match(success, /لكن تعذّر تحديث قائمة السجلات/)
  assert.match(success, /يتطلب أيضًا أهلية القرية/); assert.equal(success.includes('تم نشر'), false)
  const missing = render(api.HeritageAdminView, { state: state('events', 'DRAFT', { record: null, review: null,
    records: null, listStatus: 'error', listError: { status: 404 }, mutationError: { status: 404 }, reviewStatus: 'required' }), store })
  assert.match(missing, /غير موجود/); assert.match(missing, /إعادة تحميل القائمة/)
})
