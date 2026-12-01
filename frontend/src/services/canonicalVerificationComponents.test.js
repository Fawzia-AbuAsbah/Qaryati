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
