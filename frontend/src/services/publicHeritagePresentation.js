export const publicHeritageSections = Object.freeze([
  { key: 'historicalOverview', title: 'نبذة تاريخية' },
  { key: 'historicalEvents', title: 'الأحداث التاريخية' },
  { key: 'heritageSites', title: 'المواقع التراثية' },
  { key: 'culturalHeritage', title: 'التراث الثقافي' },
].map(Object.freeze))

export const publicSiteLabels = Object.freeze({ ARCHAEOLOGICAL: 'موقع أثري', TRADITIONAL_BUILDING: 'مبنى تقليدي',
  SPRING: 'عين ماء', RELIGIOUS: 'موقع ديني', VIEWPOINT: 'مطلّ', OTHER: 'أخرى' })
export const publicCultureLabels = Object.freeze({ CRAFT: 'حرفة', FOOD: 'مأكولات', TRADITION: 'تقاليد',
  PRACTICE: 'ممارسات ثقافية', OTHER: 'أخرى' })

export function formatPublicHistoricalDate(event) {
  switch (event.datePrecision) {
    case 'EXACT': return `التاريخ: ${event.eventDate}`
    case 'YEAR': return `سنة ${event.yearFrom}`
    case 'PERIOD': return `من سنة ${event.yearFrom} إلى سنة ${event.yearTo}`
    case 'UNKNOWN': return 'التاريخ غير معروف'
    default: throw new TypeError('Unknown public historical date precision')
  }
}

export function publicHeritageErrorMessage(error) {
  if (error?.status === 404) return 'القرية غير متاحة للعرض العام حاليًا.'
  if (error?.kind === 'network') return 'تعذّر الاتصال بالخدمة. أعد المحاولة.'
  if (error instanceof TypeError || error?.kind === 'malformed-response') return 'تعذّر عرض البيانات المستلمة. أعد المحاولة.'
  return 'تعذّر تحميل هذا القسم. أعد المحاولة.'
}
