import { createLogger } from 'vite'

export const defaultApiProxyTarget = 'http://127.0.0.1:8080'
export const apiProxyContext = '^/api/v1(?:/|\\?|$)'

export function resolveApiProxyTarget(value = defaultApiProxyTarget) {
  const invalid = () => new Error('DEV_API_PROXY_TARGET must be an absolute HTTP(S) origin without credentials, path, query or fragment.')
  if (typeof value !== 'string') throw invalid()
  const input = value.trim()
  if (!/^https?:\/\/[^/?#\\\s]+\/?$/iu.test(input)) throw invalid()
  let url
  try { url = new URL(input) } catch { throw invalid() }
  if (!url.hostname || url.username || url.password || url.pathname !== '/' || url.search || url.hash) throw invalid()
  return url.origin
}

export function createApiProxy(target) {
  return { [apiProxyContext]: { target: resolveApiProxyTarget(target), changeOrigin: true, secure: true } }
}

// ANSI escape sequences: CSI (7- and 8-bit), OSC (BEL or ST terminated) and other
// two-character escapes (ESC + 0x30-0x7E, e.g. ESC c, ESC 7). Vite colours proxy-error
// labels with picocolors whenever the terminal supports colour, so classification must
// ignore this formatting. Stripping is used only to classify; logged text is replaced.
// eslint-disable-next-line no-control-regex -- Matching terminal control sequences is the purpose.
const ansiSequences = /\u001b\[[0-?]*[ -/]*[@-~]|\u009b[0-?]*[ -/]*[@-~]|\u001b\][^\u0007\u001b]*(?:\u0007|\u001b\\)|\u001b[0-~]/gu
const proxyErrorLabel = /\b(?:http|ws) proxy(?: socket| bypass)? error:/u

export function stripAnsi(text) {
  return text.replace(ansiSequences, '')
}

// Vite's default proxy-error message includes the entire request URL. Never log
// API query values, headers, payloads or upstream error stacks on that path.
export function createApiProxyLogger(logger = createLogger()) {
  const error = logger.error.bind(logger)
  logger.error = (message, options) => {
    if (typeof message === 'string' && proxyErrorLabel.test(stripAnsi(message))) {
      error('API proxy connection failed. Check DEV_API_PROXY_TARGET and whether the backend is available.', { timestamp: true })
    } else error(message, options)
  }
  return logger
}
