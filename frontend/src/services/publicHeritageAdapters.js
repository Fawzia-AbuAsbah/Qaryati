const fields = Object.freeze({
  historicalOverview: ['overview'],
  historicalEvents: ['title', 'description', 'eventDate', 'yearFrom', 'yearTo', 'datePrecision'],
  heritageSites: ['name', 'siteType', 'description'],
  culturalHeritage: ['name', 'heritageType', 'description'],
})
const pageFields = ['content', 'page', 'size', 'totalElements', 'totalPages']
const maxInt = 2147483647

export const publicDatePrecisions = Object.freeze(['EXACT', 'YEAR', 'PERIOD', 'UNKNOWN'])
export const publicSiteTypes = Object.freeze(['ARCHAEOLOGICAL', 'TRADITIONAL_BUILDING', 'SPRING', 'RELIGIOUS', 'VIEWPOINT', 'OTHER'])
export const publicCultureTypes = Object.freeze(['CRAFT', 'FOOD', 'TRADITION', 'PRACTICE', 'OTHER'])

function object(value, expected) {
  if (value === null || typeof value !== 'object' || Array.isArray(value)
    || Object.keys(value).length !== expected.length || expected.some(key => !Object.hasOwn(value, key)))
    throw new TypeError('Invalid public Heritage object shape')
}
function text(value, nullable = false, maximum = Infinity) {
  if (nullable && value === null) return null
  if (typeof value !== 'string' || value.length > maximum || (!nullable && !value.trim()))
    throw new TypeError('Invalid public Heritage text')
  return value
}
function integer(value, minimum = 0, maximum = Number.MAX_SAFE_INTEGER) {
  if (!Number.isSafeInteger(value) || value < minimum || value > maximum)
    throw new TypeError('Invalid public Heritage integer')
  return value
}
function enumeration(value, allowed) {
  if (!allowed.includes(value)) throw new TypeError('Unknown public Heritage enum')
  return value
}
function year(value) { return value === null ? null : integer(value, 1, 2200) }
function localDate(value) {
  if (value === null) return null
  const parts = typeof value === 'string' && /^([+-]?\d{4,9})-(\d{2})-(\d{2})$/.exec(value)
  if (!parts) throw new TypeError('Invalid public historical date')
  const y = Number(parts[1]), m = Number(parts[2]), d = Number(parts[3])
  const canonicalYear = y < 0 ? `-${String(-y).padStart(4, '0')}`
    : y > 9999 ? `+${y}` : String(y).padStart(4, '0')
  const leap = y % 4 === 0 && (y % 100 !== 0 || y % 400 === 0)
  const days = [31, leap ? 29 : 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31]
  if (parts[1] !== canonicalYear || m < 1 || m > 12 || d < 1 || d > days[m - 1])
    throw new TypeError('Invalid public historical date')
  return value // Java LocalDate, including signed years; never a JS Date or timezone conversion.
}

export function adaptPublicHistoricalOverview(dto) {
  object(dto, fields.historicalOverview)
  return Object.freeze({ overview: dto.overview === null ? null : text(dto.overview) })
}
export function adaptPublicHistoricalEvent(dto) {
  object(dto, fields.historicalEvents)
  const eventDate = localDate(dto.eventDate), yearFrom = year(dto.yearFrom), yearTo = year(dto.yearTo)
  const datePrecision = enumeration(dto.datePrecision, publicDatePrecisions)
  const valid = datePrecision === 'EXACT' ? eventDate !== null && yearFrom === null && yearTo === null
    : datePrecision === 'YEAR' ? eventDate === null && yearFrom !== null && yearTo === null
      : datePrecision === 'PERIOD' ? eventDate === null && yearFrom !== null && yearTo !== null && yearTo >= yearFrom
        : eventDate === null && yearFrom === null && yearTo === null
  if (!valid) throw new TypeError('Inconsistent public historical date precision')
  return Object.freeze({ title: text(dto.title, false, 250), description: text(dto.description),
    eventDate, yearFrom, yearTo, datePrecision })
}
export function adaptPublicHeritageSite(dto) {
  object(dto, fields.heritageSites)
  return Object.freeze({ name: text(dto.name, false, 250), siteType: enumeration(dto.siteType, publicSiteTypes),
    description: text(dto.description, true) })
}
export function adaptPublicCulturalHeritage(dto) {
  object(dto, fields.culturalHeritage)
  return Object.freeze({ name: text(dto.name, false, 200), heritageType: enumeration(dto.heritageType, publicCultureTypes),
    description: text(dto.description) })
}

export function publicHeritageRequest({ page = 0, size = 20 } = {}) {
  integer(page, 0, maxInt); integer(size, 1, 100)
  if (page * size > maxInt) throw new TypeError('Public Heritage offset overflow')
  return Object.freeze({ page, size })
}
const collectionAdapters = Object.freeze({ historicalEvents: adaptPublicHistoricalEvent,
  heritageSites: adaptPublicHeritageSite, culturalHeritage: adaptPublicCulturalHeritage })

export function adaptPublicHeritagePage(dto, section, requested) {
  if (!Object.hasOwn(collectionAdapters, section)) throw new TypeError('Unknown public Heritage collection')
  object(dto, pageFields)
  const { page, size } = publicHeritageRequest(dto)
  const totalElements = integer(dto.totalElements), totalPages = integer(dto.totalPages, 0, maxInt)
  if (!Array.isArray(dto.content) || totalPages !== Math.ceil(totalElements / size)
    || (requested && (page !== requested.page || size !== requested.size)))
    throw new TypeError('Inconsistent public Heritage pagination')
  const expected = page < totalPages ? Math.min(size, totalElements - page * size) : 0
  if (dto.content.length !== expected) throw new TypeError('Public Heritage content differs from its totals')
  return Object.freeze({ page, size, totalElements, totalPages,
    items: Object.freeze(dto.content.map(collectionAdapters[section])), empty: dto.content.length === 0 })
}
