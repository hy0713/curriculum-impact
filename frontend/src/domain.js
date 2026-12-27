export const periods = { FIRST: '上半学期', SECOND: '下半学期', FULL: '全学期', UNKNOWN: '未注明时间段' }
export const statuses = {
  CHANGED: '已变更',
  ADDED: '目录新增',
  REMOVED: '目录移除',
  PENDING: '未建立对应',
  UNCHANGED: '字段未变',
}
export const correspondenceTypes = {
  EQUIVALENT: '同名对应',
  RENAME: '名称 / 课内安排调整',
  MERGE: '理论与实践整合',
  SPLIT: '独立设课拆分',
  RESTRUCTURED: '课程 / 系列重组',
  ADDED: '目录新增',
  REMOVED: '目录移除',
}
export function newRecord(planId, kind, source) {
  const course = kind === 'courses'
  const id = (course ? 'C' : 'P') + crypto.randomUUID().replaceAll('-', '')
  const base = { id, planId, source, sourcePage: 0, note: '' }
  return course
    ? {
        ...base,
        name: '',
        code: '',
        credits: 2,
        semester: '1',
        period: 'UNKNOWN',
        selectionGroup: 'REQUIRED',
        module: '',
        included: true,
        creditSemester: null,
      }
    : { ...base, fromId: null, toId: null, fromName: '', toName: '', enabled: true }
}
export function fixedSemester(course) {
  return /^[1-8]$/.test(course.semester) ? Number(course.semester) : null
}
export function moveCourse(moves, course, semester, period) {
  const remaining = moves.filter((m) => m.courseId !== course.id)
  if (course.semester === String(semester) && course.period === period) return remaining
  return [...remaining, { courseId: course.id, semester: String(semester), period }]
}
export function searchKey(text) {
  return text.normalize('NFKC').trim().toLowerCase()
}
export function matchesCourse(c, query) {
  return [c.name, c.code, c.id].some((text) => text && searchKey(text).includes(query))
}
export function semesterInput(text) {
  // Preserve original dash variants already accepted by the catalogue. Never join separate digits.
  return text.trim()
    .replace(/[０-９／－]/g, (c) => String.fromCharCode(c.charCodeAt(0) - 0xfee0))
    .replace(/到|至|~|～|−/g, '-')
    .replace(/\s*([/—–-])\s*/g, '$1')
}
export function graphOption(courses, edges, highlightIds = [], roam = true) {
  const visibleIds = new Set(courses.map((c) => c.id))
  const positions = new Map()
  const colors = { FIRST: '#316ed8', SECOND: '#7374dc', FULL: '#7283ad', UNKNOWN: '#8d9aaf' }
  const data = courses.map((c) => {
    const sem = fixedSemester(c) || 9
    const row = positions.get(sem) || 0
    positions.set(sem, row + 1)
    const highlighted = highlightIds.includes(c.id)
    return {
      ...c,
      x: (sem - 1) * 128,
      y: row * 68 + (sem - 1) * 12,
      symbolSize: highlighted ? 32 : 26,
      itemStyle: { color: highlighted ? '#e99a3a' : colors[c.period], borderWidth: 2, borderColor: '#fff' },
    }
  })
  // The graph auto-fits coordinates but not text. Keep one layout unit per CSS pixel,
  // including ECharts' two-unit extent for a single row or column.
  function span(axis) {
    const values = data.map((n) => n[axis])
    return Math.max(2, Math.max(...values) - Math.min(...values))
  }
  return {
    animation: false,
    tooltip: {
      renderMode: 'richText',
      formatter: (p) =>
        p.dataType === 'edge'
          ? `${p.data.rawFrom} → ${p.data.rawTo}`
          : `${p.data.name}\n${p.data.credits} 学分 · 第${p.data.semester || '?'}学期\n${periods[p.data.period]}`,
    },
    series: [
      {
        type: 'graph',
        layout: 'none',
        width: span('x'),
        height: span('y'),
        roam,
        draggable: false,
        scaleLimit: { min: 1, max: 3 },
        label: {
          show: true,
          position: 'bottom',
          fontSize: 12,
          color: '#36506e',
          width: 116,
          overflow: 'truncate',
          ellipsis: '…',
        },
        emphasis: { focus: 'adjacency', lineStyle: { width: 3 } },
        edgeSymbol: ['none', 'arrow'],
        edgeSymbolSize: 7,
        lineStyle: { color: '#b1c1d4', curveness: 0.12, width: 1.2, opacity: 0.65 },
        data,
        links: edges
          .filter((e) => e.enabled && visibleIds.has(e.fromId) && visibleIds.has(e.toId))
          .map((e) => ({ source: e.fromId, target: e.toId, rawFrom: e.fromName, rawTo: e.toName })),
      },
    ],
  }
}
