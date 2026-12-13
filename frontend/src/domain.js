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
export function graphOption(courses, edges, highlightIds = []) {
  const visibleIds = new Set(courses.map((c) => c.id))
  const positions = new Map()
  const colors = { FIRST: '#316ed8', SECOND: '#7374dc', FULL: '#7283ad', UNKNOWN: '#8d9aaf' }
  return {
    animationDurationUpdate: 250,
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
        roam: true,
        draggable: false,
        zoom: 0.85,
        label: {
          show: true,
          position: 'bottom',
          fontSize: 10,
          color: '#36506e',
          formatter: (p) => (p.name.length > 10 ? `${p.name.slice(0, 9)}…` : p.name),
        },
        emphasis: { focus: 'adjacency', lineStyle: { width: 3 } },
        edgeSymbol: ['none', 'arrow'],
        edgeSymbolSize: 7,
        lineStyle: { color: '#b1c1d4', curveness: 0.12, width: 1.2, opacity: 0.65 },
        data: courses.map((c) => {
          const sem = fixedSemester(c) || 9,
            row = positions.get(sem) || 0
          positions.set(sem, row + 1)
          return {
            ...c,
            x: (sem - 1) * 180,
            y: row * 62 + (sem - 1) * 24,
            symbolSize: highlightIds.includes(c.id) ? 23 : 14,
            itemStyle: {
              color: highlightIds.includes(c.id) ? '#e99a3a' : colors[c.period],
              borderWidth: 2,
              borderColor: '#fff',
            },
          }
        }),
        links: edges
          .filter((e) => e.enabled && visibleIds.has(e.fromId) && visibleIds.has(e.toId))
          .map((e) => ({ source: e.fromId, target: e.toId, rawFrom: e.fromName, rawTo: e.toName })),
      },
    ],
  }
}
