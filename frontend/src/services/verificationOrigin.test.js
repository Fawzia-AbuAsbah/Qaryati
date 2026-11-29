import assert from 'node:assert/strict'
import test from 'node:test'
import { fileURLToPath } from 'node:url'
import { createElement } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { createServer } from 'vite'
import react from '@vitejs/plugin-react'
import {
  adaptVerification, adaptVerificationHistory, legacyVerificationOriginLabel, verificationBody, verificationOrigin,
  verificationOriginLabel, verificationOriginLabels, verificationOrigins,
} from './verificationContracts.js'

const legacy = { id: 7, entityType: 'VILLAGE', entityId: 42, reviewerUserId: 12, decision: 'VERIFIED', reason: null, reviewedAt: '2026-11-27T10:00:00Z' }

test('origins and Arabic labels match the server-assigned contract', () => {
  assert.deepEqual(verificationOrigins, ['MANUAL', 'CANONICAL'])
  assert.equal(verificationOriginLabels.MANUAL, 'قرار مراجعة استشاري')
  assert.equal(verificationOriginLabels.CANONICAL, 'قرار اعتماد رسمي')
  assert.equal(verificationOriginLabel(null), legacyVerificationOriginLabel)
  assert.notEqual(legacyVerificationOriginLabel, verificationOriginLabels.CANONICAL)
  assert.notEqual(legacyVerificationOriginLabel, verificationOriginLabels.MANUAL)
})

test('legacy responses without origin (or with null) stay unclassified and are never inferred to be canonical', () => {
  assert.equal(adaptVerification(legacy, '42').origin, null)
  assert.equal(adaptVerification({ ...legacy, origin: null }, '42').origin, null)
  assert.equal(verificationOrigin(undefined), null)
})

test('new responses keep their exact origin', () => {
  for (const origin of verificationOrigins) assert.equal(adaptVerification({ ...legacy, origin }, '42').origin, origin)
  const history = adaptVerificationHistory([{ ...legacy, id: 9, origin: 'CANONICAL' }, { ...legacy, id: 8, origin: 'MANUAL' }, legacy], '42')
  assert.deepEqual(history.map(record => record.origin), ['CANONICAL', 'MANUAL', null])
})

test('unknown or malformed origin values are rejected', () => {
  for (const origin of ['canonical', 'Manual', 'OFFICIAL', 'LEGACY', '', 1, true, {}, ['MANUAL']]) {
    assert.throws(() => adaptVerification({ ...legacy, origin }, '42'), TypeError, JSON.stringify(origin))
  }
})

test('manual decision requests never carry an origin', () => {
  const body = verificationBody('42', 'VERIFIED', null)
  assert.equal(Object.hasOwn(body, 'origin'), false)
  assert.deepEqual(Object.keys(body).sort(), ['decision', 'entityId', 'entityType', 'reason'])
})

// Actual JSX through an isolated Vite SSR graph: no listener, no backend, no effects.
let server, panel
test.before(async () => {
  server = await createServer({
    root: fileURLToPath(new URL('../../', import.meta.url)), configFile: false, envDir: false,
    cacheDir: 'node_modules/.vite-verification-origin', logLevel: 'silent', plugins: [react()],
    server: { middlewareMode: true, hmr: false, watch: null }, optimizeDeps: { noDiscovery: true, include: [] },
  })
  panel = await server.ssrLoadModule('/src/components/VerificationPanel.jsx')
})
test.after(async () => { await server?.close() })

test('each decision shows its origin label, with a neutral label for legacy records', () => {
  const render = origin => renderToStaticMarkup(createElement(panel.RecordedDecision,
    { record: adaptVerification({ ...legacy, origin }, '42') }))
  assert.match(render('MANUAL'), /قرار مراجعة استشاري/)
  assert.match(render('CANONICAL'), /قرار اعتماد رسمي/)
  const unknown = render(undefined)
  assert.match(unknown, /قرار سابق غير مصنّف المصدر/)
  assert.doesNotMatch(unknown, /قرار اعتماد رسمي|قرار مراجعة استشاري/)
})

test('the manual decision form explains that it never changes the official village status', () => {
  const html = renderToStaticMarkup(createElement(panel.VerificationForm,
    { villageId: '42', store: { submit() { assert.fail('SSR must not submit') } }, pending: false, error: null, disabled: false }))
  assert.match(html, /تسجيل قرار مراجعة استشاري/)
  assert.match(html, /لا يعتمد القرية ولا يغيّر حالتها الرسمية/)
  assert.doesNotMatch(html, /origin/i)
})
