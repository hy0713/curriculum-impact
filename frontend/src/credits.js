export function allowedCreditSemesters(course) {
  const raw = course.semester || ''
  if (!raw) return [1, 2, 3, 4, 5, 6, 7, 8]
  const values = []
  for (const part of raw.split('/')) {
    if (/^[1-8][-—–][1-8]$/.test(part)) {
      if (Number(part[0]) > Number(part[2])) return []
      for (let i = Number(part[0]); i <= Number(part[2]); i++) values.push(i)
    } else values.push(...(part.match(/[1-8]/g) || []).map(Number))
  }
  return [...new Set(values)]
}
export function allocationCourses(courses, selected) {
  return courses.filter(
    (c) =>
      c.included &&
      (c.selectionGroup === 'REQUIRED' || selected.includes(c.id)) &&
      (!c.semester || allowedCreditSemesters(c).length > 1),
  )
}
export function cleanCreditOverrides(courses, overrides) {
  const byId = new Map(courses.map((c) => [c.id, c]))
  return Object.fromEntries(
    Object.entries(overrides || {}).filter(([id, term]) => {
      const c = byId.get(id)
      return c?.included && Number.isInteger(term) && allowedCreditSemesters(c).includes(term)
    }),
  )
}
