import { computed, reactive, markRaw, watch, nextTick } from 'vue'
import { api, downloadReport } from './api'
import { moveCourse } from './domain'
import { cleanCreditOverrides } from './credits'

function read(key) {
  try {
    const value = JSON.parse(localStorage.getItem('curriculum-' + key))
    if (value && typeof value === 'object' && !Array.isArray(value)) return value
  } catch {
    /* Ignore malformed preferences. */
  }
  return {}
}
const settings = read('analysis-settings')
const choices = {
  [settings.oldPlanId || '2022']: settings.oldSelectedIds,
  [settings.newPlanId || '2026']: settings.newSelectedIds,
  ...settings.selectedByPlan,
}
const views = new Map()
const empty = { plans: [], courses: [], prerequisites: [], mappings: [], correspondences: [] }
export const s = reactive({
  page: 'overview',
  showUnbound: false,
  openRevisionId: '',
  workspace: empty,
  loading: true,
  busy: false,
  error: '',
  toast: '',
  refreshVersion: 0,
  request: {
    oldPlanId: '2022',
    newPlanId: '2026',
    oldSelectedIds: [],
    newSelectedIds: [],
    semesterOverrides: settings.semesterOverrides || {},
    allowSameSemesterHalves: settings.allowSameSemesterHalves !== false,
  },
  movesByPlan: {},
  trialNames: {},
  get moves() {
    return this.movesByPlan[this.boardPlanId] || []
  },
  set moves(value) {
    this.movesByPlan[this.boardPlanId] = value
  },
  planId: '2026',
  boardPlanId: '2026',
  timetables: read('timetables'),
  scenarios: [],
  focusId: '',
  preflightId: '',
  analysis: null,
  preview: null,
  impact: null,
  preflight: null,
  repairs: null,
  comparison: null,
})
const byId = computed(() => new Map(s.workspace.courses.map((c) => [c.id, c])))
const byPlan = computed(() => Map.groupBy(s.workspace.courses, (c) => c.planId))
export const course = (id) => byId.value.get(id)
export const courses = (id) => byPlan.value.get(id) || []
export const selected = (id) => (id === s.request.oldPlanId ? s.request.oldSelectedIds : s.request.newSelectedIds)
export const majors = computed(() => [...new Set(s.workspace.plans.map((p) => p.major))])
export const activePlans = computed(() =>
  [s.request.oldPlanId, s.request.newPlanId].map((id) => s.workspace.plans.find((p) => p.id === id)).filter(Boolean),
)
export const activeMajor = computed(() => activePlans.value[0]?.major)
export const coursePlans = computed(() => activePlans.value.filter((p) => courses(p.id).length))
export const inPair = (g) => g.oldPlanId === s.request.oldPlanId && g.newPlanId === s.request.newPlanId
export const canCompare = computed(
  () =>
    coursePlans.value.length === 2 ||
    s.workspace.mappings.some(inPair) ||
    s.workspace.correspondences.some((g) => inPair(g) && g.status !== 'REJECTED'),
)

function valid(id, list) {
  return Array.isArray(list) ? list.filter((key) => course(key)?.planId === id) : []
}
export function selectMajor(major) {
  if (major === activeMajor.value) return
  const plans = s.workspace.plans
    .filter((p) => p.major === major)
    .sort((a, b) => a.versionLabel.localeCompare(b.versionLabel, undefined, { numeric: true }))
  const old = plans.length > 1 ? plans[0].id : '',
    next = plans.at(-1).id
  const id = plans.findLast((p) => courses(p.id).length)?.id || next
  views.set(activeMajor.value, { planId: s.planId, boardPlanId: s.boardPlanId })
  const view = views.get(major) || { planId: id, boardPlanId: id }
  Object.assign(s.request, {
    oldPlanId: old,
    newPlanId: next,
    oldSelectedIds: valid(old, choices[old]),
    newSelectedIds: valid(next, choices[next]),
  })
  Object.assign(s, view, { focusId: '', preflightId: '', analysis: null, preview: null, error: '' })
}
function pruneMoves() {
  for (const [planId, moves] of Object.entries(s.movesByPlan)) {
    s.movesByPlan[planId] = moves.filter((m) => {
      const c = course(m.courseId)
      return c?.planId === planId && (c.semester !== m.semester || c.period !== m.period)
    })
  }
}
export function resetReplacedPlan(id) {
  delete s.movesByPlan[id]
  delete s.trialNames[id]
  s.timetables[id] = []
  choices[id] = []
  s.request[id === s.request.oldPlanId ? 'oldSelectedIds' : 'newSelectedIds'] = []
  for (const c of courses(id)) delete s.request.semesterOverrides[c.id]
  if (s.boardPlanId === id) s.preflightId = ''
  s.focusId = ''
  s.impact = null
}
let timer,
  actions = 0
export function notify(message) {
  s.toast = message
  clearTimeout(timer)
  timer = setTimeout(() => (s.toast = ''), 3800)
}
export async function action(fn, message) {
  actions++
  s.busy = true
  s.error = ''
  try {
    const value = await fn()
    if (message) notify(message)
    return value
  } catch (e) {
    s.error = e.message
  } finally {
    s.busy = --actions > 0
  }
}

// Each result has its own generation. Stale successes and errors are discarded together.
function task(key, load) {
  let version = 0,
    timer
  const busy = key + 'Busy',
    error = key + 'Error'
  function run(enabled = true, delay = 0) {
    const id = ++version
    clearTimeout(timer)
    s[busy] = enabled
    if (s[error] === s.error) s.error = ''
    s[error] = ''
    if (!enabled) {
      s[key] = null
      return
    }
    async function execute() {
      try {
        const result = await load()
        if (id === version) s[key] = markRaw(result)
      } catch (e) {
        if (id === version) {
          s[key] = null
          s.error = s[error] = e.message
        }
      } finally {
        if (id === version) s[busy] = false
      }
    }
    if (delay) timer = setTimeout(execute, delay)
    else return execute()
  }
  return run
}
export function scheduleRequest() {
  const planId = s.boardPlanId
  const semesterOverrides = Object.fromEntries(
    Object.entries(s.request.semesterOverrides).filter(([id]) => course(id)?.planId === planId),
  )
  return {
    planId,
    moves: s.moves,
    selectedIds: selected(planId),
    semesterOverrides,
    allowSameSemesterHalves: s.request.allowSameSemesterHalves,
    timetable: s.timetables[planId] || [],
  }
}
const analyze = task('analysis', () => api('/analysis', s.request))
const impact = task('impact', () => api('/impact/' + s.focusId, s.request))
const preview = task('preview', () => api('/scenarios/preview', scheduleRequest()))
const preflight = task('preflight', () =>
  api('/scenarios/preflight', { courseId: s.preflightId, request: scheduleRequest() }),
)
let repairVersion = 0
export function discardRepairs() {
  repairVersion++
  s.repairs = null
}
export async function refresh() {
  await Promise.all([reloadWorkspace(), api('/scenarios').then((list) => (s.scenarios = list))])
}
async function reloadWorkspace() {
  const data = await api('/workspace')
  s.workspace = markRaw(data)
  const r = s.request
  r.oldSelectedIds = valid(r.oldPlanId, choices[r.oldPlanId])
  r.newSelectedIds = valid(r.newPlanId, choices[r.newPlanId])
  pruneMoves()
  for (const [id, slots] of Object.entries(s.timetables))
    s.timetables[id] = Array.isArray(slots) ? slots.filter((t) => course(t?.courseId)?.planId === id) : []
  if (!course(s.focusId)) s.focusId = ''
  if (!course(s.preflightId)) s.preflightId = ''
  const overrides = cleanCreditOverrides(data.courses, r.semesterOverrides)
  if (Object.keys(overrides).length !== Object.keys(r.semesterOverrides).length)
    notify('已清理失效的学分学期设置，请按当前课程范围重新分配')
  r.semesterOverrides = overrides
  s.refreshVersion++
  await nextTick()
  await analyze()
}
export async function initialize() {
  await action(refresh)
  s.loading = false
}
export function chooseCourse(id) {
  s.focusId = id
  s.impact = null
  return impact()
}
export function move(id, semester, period) {
  const c = course(id)
  if (c?.planId !== s.boardPlanId) return
  s.moves = moveCourse(s.moves, c, semester, period)
  s.preflightId = id
}
export function repair(keepSelectedMove, maxExtraCourses) {
  const ticket = ++repairVersion
  return action(async () => {
    try {
      const result = await api('/scenarios/repairs', {
        request: scheduleRequest(),
        courseId: s.preflightId,
        keepSelectedMove,
        maxExtraCourses,
      })
      if (ticket === repairVersion) s.repairs = result
    } catch (e) {
      if (ticket === repairVersion) throw e
    }
  })
}
export function compareRequest(scenarioIds) {
  const { moves, ...common } = scheduleRequest()
  return { ...common, scenarioIds }
}
export function toggleGroup(plan, group, on) {
  const members = new Set(
    courses(plan)
      .filter((c) => c.included && c.selectionGroup === group)
      .map((c) => c.id),
  )
  const ids = selected(plan).filter((id) => !members.has(id))
  if (on) ids.push(...members)
  s.request[plan === s.request.oldPlanId ? 'oldSelectedIds' : 'newSelectedIds'] = ids
}
export function exportReport() {
  return action(
    () =>
      s.page === 'schedule' ? downloadReport(scheduleRequest(), null, true) : downloadReport(s.request, s.focusId),
    '报告已导出，可在浏览器中打印为PDF',
  )
}

watch(s.request, (r) => {
  choices[r.oldPlanId] = r.oldSelectedIds
  choices[r.newPlanId] = r.newSelectedIds
  localStorage.setItem('curriculum-analysis-settings', JSON.stringify({ ...r, selectedByPlan: choices }))
  analyze(true, 120)
})
watch([() => s.focusId, () => s.refreshVersion, s.request], ([id], [old]) => {
  if (!id || id === old) impact(!!id, 120)
})
watch(s.timetables, (value) => localStorage.setItem('curriculum-timetables', JSON.stringify(value)))
export const trialKey = computed(() => JSON.stringify(scheduleRequest()))
watch([trialKey, () => s.refreshVersion, () => s.page === 'schedule'], () => {
  s.comparison = null
  preview(s.page === 'schedule', 80)
})
watch([trialKey, () => s.refreshVersion, () => s.preflightId], () => {
  discardRepairs()
  preflight(!!s.preflightId, 100)
})
