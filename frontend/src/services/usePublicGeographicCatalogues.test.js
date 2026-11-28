import assert from 'node:assert/strict'
import test from 'node:test'
import { createElement } from 'react'
import { renderToStaticMarkup } from 'react-dom/server'
import { catalogueName, usePublicGeographicCatalogues } from './usePublicGeographicCatalogues.js'

function CatalogueProbe(props) {
  const catalogues = usePublicGeographicCatalogues(props)
  return createElement('output', {
    'data-governorates': catalogues.governorates.status,
    'data-local-authorities': catalogues.localAuthorities.status,
  })
}

function statuses(props) {
  const markup = renderToStaticMarkup(createElement(CatalogueProbe, props))
  return {
    governorates: /data-governorates="([^"]+)"/.exec(markup)?.[1],
    localAuthorities: /data-local-authorities="([^"]+)"/.exec(markup)?.[1],
  }
}

test('catalogue hook derives unavailable and idle states without requests outside API mode', () => {
  let calls = 0
  const service = { mode: 'mock', available: true,
    listGovernorates() { calls += 1 }, listLocalAuthorities() { calls += 1 } }
  assert.deepEqual(statuses({ service, governorateId: 2 }), { governorates: 'unavailable', localAuthorities: 'idle' })
  assert.equal(calls, 0)
})

test('catalogue hook derives loading states for an API service before asynchronous catalogue completion', () => {
  let calls = 0
  const service = { mode: 'api', available: true,
    listGovernorates() { calls += 1 }, listLocalAuthorities() { calls += 1 } }
  assert.deepEqual(statuses({ service, governorateId: 2 }), { governorates: 'loading', localAuthorities: 'loading' })
  assert.equal(calls, 0)
})

test('catalogueName remains null-safe for unavailable or incomplete catalogue data', () => {
  assert.equal(catalogueName({ items: [{ backendId: 2, name: 'Bethlehem' }] }, 2), 'Bethlehem')
  assert.equal(catalogueName({ items: [] }, 2), null)
  assert.equal(catalogueName(null, 2), null)
})
