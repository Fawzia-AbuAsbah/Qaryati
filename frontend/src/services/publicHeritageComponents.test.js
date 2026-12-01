import assert from 'node:assert/strict'
import test from 'node:test'
import { fileURLToPath } from 'node:url'
import { createElement } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { MemoryRouter, Routes, Route } from 'react-router-dom'
import { createServer } from 'vite'
import react from '@vitejs/plugin-react'
import { publicHeritageSections, publicHeritageErrorMessage } from './publicHeritagePresentation.js'
import { createPublicHeritageService } from './publicHeritageService.js'

// Actual JSX/React rendering without a DOM, listener or backend. Only the existing
// parent-detail data hook is replaced. The new section stores/services are real;
// SSR does not run effects. Request lifecycles are exercised in the store tests.
let server, components, explorer, AuthContext
test.before(async () => {
  server = await createServer({
    root: fileURLToPath(new URL('../../', import.meta.url)), configFile: false, envDir: false,
    cacheDir: 'node_modules/.vite-phase64a-tests', logLevel: 'silent',
    define: { 'import.meta.env.VITE_VILLAGE_EXPLORER_MODE': JSON.stringify('api') },
    plugins: [{ name: 'public-detail-data-fixture', enforce: 'pre', load(id) {
      if (id.replaceAll('\\', '/').endsWith('/src/services/useExplorerData.js')) return `
        let result = { loading: true };
        export function setResult(value) { result = value; }
        export function useExplorerData() { return result; }`
    } }, react()],
    server: { middlewareMode: true, hmr: false, watch: null },
    optimizeDeps: { noDiscovery: true, include: [] },
  })
  const [sections, details, hook, auth, service, population] = await Promise.all([
    server.ssrLoadModule('/src/components/PublicHeritageSections.jsx'),
    server.ssrLoadModule('/src/components/ApiVillageDetails.jsx'),
    server.ssrLoadModule('/src/services/useExplorerData.js'),
    server.ssrLoadModule('/src/auth/authContext.js'),
    server.ssrLoadModule('/src/services/publicHeritageService.js'),
    server.ssrLoadModule('/src/components/PublicPopulationSection.jsx'),
  ])
  assert.equal(service.publicHeritageService.mode, 'api')
  components = { View: sections.PublicHeritageView, Sections: sections.default, Details: details.default,
    Population: population.PublicPopulationView }
  explorer = hook; AuthContext = auth.AuthContext
})
test.after(async () => { await server?.close() })

const event = { title: 'حدث آمن', description: 'وصف الحدث', datePrecision: 'YEAR', eventDate: null, yearFrom: 1, yearTo: null }
const records = { historicalEvents: event, heritageSites: { name: 'عين الماء', siteType: 'SPRING', description: null },
  culturalHeritage: { name: 'التطريز', heritageType: 'CRAFT', description: 'حرفة تقليدية' } }
const page = (key, patch = {}) => ({ page: 0, size: 20, totalElements: 1, totalPages: 1,
  items: [records[key]], empty: false, ...patch })
const ready = data => ({ status: 'ready', page: 0, data, error: null })
const render = (Component, props) => renderToStaticMarkup(createElement(Component, props))
const view = (section, state, rest = {}) => render(components.View, { section, state, onRetry() {}, onPage() {}, ...rest })

for (const section of publicHeritageSections) {
  test(`${section.key}: actual loading, empty, success and error rendering stay distinct`, () => {
    const loading = view(section, { status: 'loading', data: null, error: null })
    assert.match(loading, /aria-busy="true"/); assert.match(loading, /role="status"/)
    const singleton = section.key === 'historicalOverview'
    const empty = view(section, ready(singleton ? { overview: null } : page(section.key,
      { items: [], empty: true, totalElements: 0, totalPages: 0 })))
    assert.match(empty, singleton ? /لا تتوفر نبذة تاريخية معتمدة/ : /لا تتوفر سجلات عامة/)
    assert.equal(empty.includes('role="alert"'), false)
    const success = view(section, ready(singleton ? { overview: 'نبذة معتمدة' } : page(section.key)))
    assert.match(success, singleton ? /نبذة معتمدة/ : section.key === 'historicalEvents' ? /وصف الحدث/
      : section.key === 'heritageSites' ? /عين ماء/ : /حرفة تقليدية/)
    assert.equal(success.includes('null'), false)
    const failure = view(section, { status: 'error', data: null, error: new Error('private stack/token') })
    assert.match(failure, /role="alert"/); assert.match(failure, /إعادة المحاولة/)
    assert.equal(failure.includes('private stack/token'), false)
    assert.equal(failure.includes('لا تتوفر سجلات عامة'), false)
  })
  test(`${section.key}: editorial text is escaped without protected fields or fabricated identities`, () => {
    const attack = '<script>alert("x")</script><img src=x onerror=alert(1)>'
    const data = section.key === 'historicalOverview' ? { overview: attack } : page(section.key,
      { items: [{ ...records[section.key], title: attack, name: attack, description: attack }] })
    const html = view(section, ready(data))
    assert.match(html, /&lt;script&gt;/); assert.equal(html.includes('<script>'), false); assert.equal(html.includes('<img'), false)
    for (const field of ['data-record-id', 'sourceId', 'verificationStatus', 'reviewerId', 'audit', 'reviewToken',
      'reviewedContentHash', 'createdAt', 'latitude', 'longitude', 'conditionNotes']) assert.equal(html.includes(field), false)
    assert.equal(/\sid=/.test(html), false)
  })
}

function buttons(node, found = []) {
  if (!node || typeof node !== 'object') return found
  if (Array.isArray(node)) { node.forEach(child => buttons(child, found)); return found }
  if (node.type === 'button') found.push(node)
  // PageState is stateless: expand it to inspect the actual GET retry handler.
  if (node.type?.name === 'PageState') buttons(node.type(node.props), found)
  else buttons(node.props?.children, found)
  return found
}
test('actual buttons wire only their own retry/page callbacks and disable invalid previous/next navigation', () => {
  const section = publicHeritageSections[1], chosen = []
  const props = { section, state: ready(page(section.key, { page: 0, totalPages: 3 })), onPage: value => chosen.push(value) }
  let controls = buttons(components.View(props))
  assert.equal(controls[0].props.disabled, true); assert.equal(controls[1].props.disabled, false)
  controls[1].props.onClick(); assert.deepEqual(chosen, [1])
  controls = buttons(components.View({ ...props, state: ready(page(section.key, { page: 2, totalPages: 3 })) }))
  assert.equal(controls[1].props.disabled, true); controls[0].props.onClick(); assert.deepEqual(chosen, [1, 1])
  let retries = 0
  controls = buttons(components.View({ section, state: { status: 'error', error: { status: 503 } }, onRetry() { retries++ } }))
  assert.equal(controls.length, 1); controls[0].props.onClick(); assert.equal(retries, 1)
})
test('out-of-range response preserves actual totals and offers explicit first-page recovery', () => {
  const section = publicHeritageSections[2], selected = []
  const data = page(section.key, { page: 4, totalPages: 2, totalElements: 21, items: [], empty: true })
  const html = view(section, ready(data))
  assert.match(html, /لا توجد سجلات في هذه الصفحة/); assert.match(html, /العودة إلى الصفحة الأولى/)
  const controls = buttons(components.View({ section, state: ready(data), onPage: value => selected.push(value) }))
  assert.equal(controls.length, 1); controls[0].props.onClick(); assert.deepEqual(selected, [0])
})
test('all historical precision labels and nullable site descriptions render without invented dates', () => {
  for (const [datePrecision, patch, expected] of [['EXACT', { eventDate: '-0001-01-01', yearFrom: null }, '-0001-01-01'],
    ['YEAR', {}, 'سنة 1'], ['PERIOD', { yearTo: 4 }, 'من سنة 1 إلى سنة 4'],
    ['UNKNOWN', { yearFrom: null }, 'التاريخ غير معروف']]) {
    const html = view(publicHeritageSections[1], ready(page('historicalEvents', { items: [{ ...event, ...patch, datePrecision }] })))
    assert.ok(html.includes(expected)); assert.equal(html.includes('Invalid Date'), false)
  }
  const html = view(publicHeritageSections[2], ready(page('heritageSites')))
  assert.equal(html.includes('غير متاح'), false); assert.match(html, /عين الماء/)
})
test('unavailable villages, transport failures and malformed responses have safe distinct Arabic messages', () => {
  const errors = [{ status: 404 }, { kind: 'network' }, new TypeError('private DTO'), { kind: 'malformed-response' }]
  for (const error of errors) {
    const html = view(publicHeritageSections[0], { status: 'error', error })
    assert.ok(html.includes(publicHeritageErrorMessage(error))); assert.match(html, /إعادة المحاولة/)
  }
  assert.notEqual(publicHeritageErrorMessage(errors[0]), publicHeritageErrorMessage(errors[1]))
  assert.notEqual(publicHeritageErrorMessage(errors[1]), publicHeritageErrorMessage(errors[2]))
})
test('section composition is gated in mock mode and every village change gives all sections new reset keys', () => {
  const noRequests = () => assert.fail('SSR/composition must not issue requests')
  const mock = createPublicHeritageService({ request: noRequests })
  assert.equal(render(components.Sections, { villageId: 'battir', service: mock }), '')
  const service = createPublicHeritageService({ mode: 'api', request: noRequests })
  const first = components.Sections({ villageId: '42', service })
  const next = components.Sections({ villageId: '43', service })
  assert.equal(first.length, 4); assert.equal(next.length, 4)
  for (let index = 0; index < 4; index++) {
    assert.notEqual(first[index].key, next[index].key)
    assert.equal(first[index].props.section.key, next[index].props.section.key)
    assert.equal(next[index].props.villageId, '43')
  }
})
test('actual API Village Details keeps identity, Population/navigation and exactly four sections during independent loading', () => {
  explorer.setResult({ loading: false, data: { id: '42', backendId: 42, name: 'قرية للاختبار',
    governorateId: 2, localAuthorityId: null, coordinates: null }, retry() {} })
  const auth = { status: 'anonymous', user: null }
  const html = renderToStaticMarkup(createElement(AuthContext.Provider, { value: auth },
    createElement(MemoryRouter, { initialEntries: ['/villages/42'] },
      createElement(Routes, null, createElement(Route, { path: '/villages/:id', element: createElement(components.Details) })))))
  assert.match(html, /قرية للاختبار/); assert.match(html, /معلومات القرية الأساسية/)
  assert.match(html, /href="\/villages"/); assert.match(html, /بيانات السكان العامة/)
  for (const section of publicHeritageSections) assert.equal(html.split(`aria-label="${section.title}"`).length - 1, 1)
  assert.match(html, /الأقسام العامة للزراعة/)
  assert.equal(html.includes('data-protected-village-id'), false)
})
test('one section error leaves sibling successes and the existing Population projection intact', () => {
  const html = publicHeritageSections.map(section => view(section, section.key === 'heritageSites'
    ? { status: 'error', error: { status: 503 } }
    : ready(section.key === 'historicalOverview' ? { overview: 'نبذة مستقلة' } : page(section.key)))).join('')
  assert.match(html, /نبذة مستقلة/); assert.match(html, /وصف الحدث/); assert.match(html, /حرفة تقليدية/)
  assert.equal(html.split('role="alert"').length - 1, 1)
  const population = render(components.Population, { state: { loading: false, data: { page: 0, size: 20,
    totalPages: 1, totalElements: 1, empty: false, items: [{ referenceYear: 2022, referenceDate: null, populationCount: 100 }] } } })
  assert.match(population, /2022/); assert.match(population, /100/)
})
