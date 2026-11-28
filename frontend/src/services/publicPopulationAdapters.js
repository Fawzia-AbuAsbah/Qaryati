const recordFields = Object.freeze(['referenceYear', 'referenceDate', 'populationCount'])
const pageFields = Object.freeze(['content', 'page', 'size', 'totalElements', 'totalPages'])

function object(value, fields, label) {
  if (value === null || typeof value !== 'object' || Array.isArray(value)
    || Object.keys(value).length !== fields.length || fields.some(field => !Object.hasOwn(value, field))) {
    throw new TypeError(`Expected ${label}`)
  }
}

function integer(value, field, minimum = 0) {
  if (!Number.isSafeInteger(value) || value < minimum) throw new TypeError(`Invalid public population ${field}`)
  return value
}

function date(value, year) {
  if (value === null) return null
  if (typeof value !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(value) || Number(value.slice(0, 4)) !== year) {
    throw new TypeError('Invalid public population referenceDate')
  }
  return value
}

export function adaptPublicPopulationRecord(dto) {
  object(dto, recordFields, 'PublicPopulationRecordResponse')
  const referenceYear = integer(dto.referenceYear, 'referenceYear', 1800)
  if (referenceYear > 2200) throw new TypeError('Invalid public population referenceYear')
  return Object.freeze({ referenceYear, referenceDate: date(dto.referenceDate, referenceYear),
    populationCount: integer(dto.populationCount, 'populationCount') })
}

export function adaptPublicPopulationPage(dto, requested) {
  object(dto, pageFields, 'PublicPopulationRecordPageResponse')
  if (!Array.isArray(dto.content)) throw new TypeError('Public population content must be an array')
  const page = integer(dto.page, 'page')
  const size = integer(dto.size, 'size', 1)
  const totalElements = integer(dto.totalElements, 'totalElements')
  const totalPages = integer(dto.totalPages, 'totalPages')
  if (size > 100 || totalPages !== Math.ceil(totalElements / size)) throw new TypeError('Inconsistent public population page')
  if (requested && (page !== requested.page || size !== requested.size)) throw new TypeError('Public population page differs from its request')
  const expected = page < totalPages ? Math.min(size, totalElements - page * size) : 0
  if (dto.content.length !== expected) throw new TypeError('Public population content does not match metadata')
  return Object.freeze({ page, size, totalElements, totalPages,
    items: Object.freeze(dto.content.map(adaptPublicPopulationRecord)), empty: dto.content.length === 0 })
}

export function publicPopulationRequest({ page = 0, size = 20 } = {}) {
  const requestedPage = integer(page, 'page')
  const requestedSize = integer(size, 'size', 1)
  if (requestedSize > 100) throw new TypeError('Invalid public population size')
  return Object.freeze({ page: requestedPage, size: requestedSize })
}
