import assert from 'node:assert/strict'
import test from 'node:test'
import { createApiClient, ApiError } from './apiClient.js'

const cases = [
  [400, 'Bad Request', 'Validation failed', '/api/v1/population-records', 'BAD_REQUEST', {}],
  [401, 'Unauthorized', 'Authentication required', '/api/v1/auth/me', 'UNAUTHORIZED', { 'WWW-Authenticate': 'Bearer' }],
  [403, 'Forbidden', 'Insufficient permissions', '/api/v1/villages/1/verify', 'FORBIDDEN', {}],
  [429, 'Too Many Requests', 'Too many login attempts', '/api/v1/auth/login', 'RATE_LIMITED', { 'Retry-After': '60' }],
]

for (const [status, error, message, path, code, headers] of cases) {
  test(`API client preserves structured HTTP ${status} through the relative API base`, async t => {
    const body = { timestamp: '2026-12-01T10:00:00Z', status, error, message, path }
    const fetchImpl = t.mock.fn(() => Response.json(body, { status, headers }))
    const request = createApiClient({ baseUrl: '/api/v1', fetchImpl })

    await assert.rejects(request(path.slice('/api/v1'.length), { method: status === 401 ? 'GET' : 'POST' }), failure => {
      assert.ok(failure instanceof ApiError)
      assert.equal(failure.status, status)
      assert.equal(failure.code, code)
      assert.equal(failure.message, message)
      assert.deepEqual(failure.details, body)
      assert.equal(failure.retryAfter, headers['Retry-After'] ?? null)
      assert.equal(failure.headers.get('WWW-Authenticate'), headers['WWW-Authenticate'] ?? null)
      return true
    })
    assert.equal(fetchImpl.mock.callCount(), 1)
    assert.equal(fetchImpl.mock.calls[0].arguments[0], path)
  })
}
