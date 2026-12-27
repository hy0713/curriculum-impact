<script setup>
import { ref, computed, nextTick } from 'vue'
import { api } from '../api'
import { s, courses, course, selected, move, action, scheduleRequest, notify, coursePlans } from '../store'
import { periods } from '../domain'
import { cleanCreditOverrides } from '../credits'
import ScheduleBoard from './ScheduleBoard.vue'
import CoursePicker from './CoursePicker.vue'
import TimetablePanel from './TimetablePanel.vue'
import RepairPanel from './RepairPanel.vue'
import ComparisonPanel from './ComparisonPanel.vue'
import TrialDraftDialog from './TrialDraftDialog.vue'
const transfer = ref(null)
const repairs = ref(null)
const search = ref('')
const targetSemester = ref('4'),
  targetPeriod = ref('SECOND'),
  name = computed({
    get: () => s.trialNames[s.boardPlanId] || '',
    set: (value) => (s.trialNames[s.boardPlanId] = value),
  }),
  view = ref('introduced')
const shownCourses = computed(() => s.preview?.courses || courses(s.boardPlanId))
const errors = computed(() => s.preview?.afterConflicts.filter((c) => c.severity === 'ERROR') || [])
const findings = computed(() => view.value === 'errors' ? errors.value : s.preview?.[view.value] || [])
const availableScenarios = computed(() => s.scenarios.filter((x) => x.planId === s.boardPlanId))
function prepareDraft(column) {
  const request = scheduleRequest()
  if (column) request.moves = column.moves
  transfer.value = {
    label: column?.name || name.value.trim() || coursePlans.value.find((p) => p.id === request.planId)?.name || '当前试调',
    request,
    planVersion: column ? s.comparison.dataFingerprint : s.preview.planVersion,
  }
}
async function save() {
  await action(async () => {
    await api('/scenarios', { name: name.value, request: scheduleRequest() })
    s.scenarios = await api('/scenarios')
    name.value = ''
  }, '试调方案已保存，原始培养方案未被覆盖')
}
function loadScenario(scenario) {
  const r = JSON.parse(scenario.payload)
  if (s.moves.length && JSON.stringify(s.moves) !== JSON.stringify(r.moves) &&
      !window.confirm('载入将替换本版当前的试调、选课和时间设置。确认继续？')) return
  const planCourses = courses(r.planId)
  const hasCourse = (id) => course(id)?.planId === r.planId
  const selectedIds = (r.selectedIds || []).filter(hasCourse)
  const timetable = (r.timetable || []).filter((entry) => hasCourse(entry?.courseId))
  const savedOverrides = r.semesterOverrides || {}
  const validOverrides = cleanCreditOverrides(planCourses, savedOverrides)
  s.boardPlanId = r.planId
  s.moves = (r.moves || []).filter((move) => {
    const current = course(move.courseId)
    return current?.planId === r.planId && (current.semester !== move.semester || current.period !== move.period)
  })
  s.timetables[r.planId] = timetable
  if (r.planId === s.request.oldPlanId) s.request.oldSelectedIds = selectedIds
  else s.request.newSelectedIds = selectedIds
  s.request.semesterOverrides = {
    ...Object.fromEntries(
      Object.entries(s.request.semesterOverrides).filter(([id]) => course(id)?.planId !== r.planId),
    ),
    ...validOverrides,
  }
  s.request.allowSameSemesterHalves = r.allowSameSemesterHalves
  s.preflightId = ''
  const staleAllocations = Object.keys(savedOverrides).length !== Object.keys(validOverrides).length
  notify(
    staleAllocations ? '已载入试调；已跳过与当前开课学期不一致的学分归属' : '已载入试调设置，依据当前原始数据重新计算',
  )
}
function switchPlan() {
  search.value = ''
  s.preview = null
  s.preflightId = ''
  s.preflight = null
}
function selectCard(id) {
  s.preflightId = id
  const c = shownCourses.value.find((x) => x.id === id)
  if (c && /^[1-8]$/.test(c.semester)) targetSemester.value = c.semester
  targetPeriod.value = c?.period || 'UNKNOWN'
}
function place(id, semester, period) {
  targetSemester.value = String(semester)
  targetPeriod.value = period
  move(id, semester, period)
}
function applyTrial() {
  place(s.preflightId, targetSemester.value, targetPeriod.value)
  const bar = document.querySelector('.trial-bar')
  if (bar.getBoundingClientRect().bottom > window.innerHeight) bar.scrollIntoView({ block: 'center' })
}
async function jump(id, filter) {
  if (filter) view.value = filter
  await nextTick()
  const target = document.getElementById(id)
  if (!target) return
  if (target.tagName === 'DETAILS') target.open = true
  target.focus({ preventScroll: true })
  target.scrollIntoView({ block: 'start' })
}
async function deleteScenario(item) {
  if (!window.confirm(`确定删除已保存的试调「${item.name}」吗？当前课表会保留。`)) return
  await action(async () => {
    await api(`/scenarios/${item.id}`, undefined, 'DELETE')
    s.scenarios = await api('/scenarios')
  }, '试调记录已删除')
}
const noEdges = computed(() => !s.preview?.coverage.boundEdges)
const destination = computed(() =>
  s.preflight?.placements.find((x) => x.semester === targetSemester.value && x.period === targetPeriod.value),
)
</script>
<template>
  <div class="page-title">
    <div>
      <span class="eyebrow">INTERACTIVE CURRICULUM PLANNER</span>
      <h1>
        课程试调表
        <span class="beta-label">实时校验</span>
      </h1>
      <p>拖动课程到目标学期与时间段，立即比较先修安排和学期负担。</p>
    </div>
    <div class="toolbar">
      <select v-model="s.boardPlanId" aria-label="试调版本" @change="switchPlan" :disabled="s.busy">
        <option v-for="p in coursePlans" :key="p.id" :value="p.id">{{ p.name }}</option>
      </select>
      <button class="primary" :disabled="!s.preview?.planVersion || s.previewBusy || s.busy" @click="prepareDraft()">
        将当前试调转为修订草稿
      </button>
    </div>
  </div>
  <p v-if="s.previewError && !s.error" role="alert" class="notice error">
    {{ s.previewError }} 当前试调结果不可用，修正后会重新计算。
  </p>
  <p v-if="s.preflightError && !s.error" role="alert" class="notice error">
    {{ s.preflightError }} 位置预检结果不可用。
  </p>
  <div v-if="s.preview?.coverage" class="notice" :class="{ info: s.preview.coverage.boundEdges }">
    先修关系覆盖 {{ s.preview.coverage.linkedCourses }} / {{ s.preview.coverage.courses }} 门课程，
    {{ s.preview.coverage.boundEdges }} 条已绑定，{{ s.preview.coverage.unresolved }} 条待绑定。
    <strong v-if="!s.preview.coverage.boundEdges">当前版本缺少可检查关系，无法判断先修顺序。</strong>
    <span v-else>检查范围为全部已绑定课程，选课只影响学分和时间提醒。</span>
  </div>
  <section id="trial-controls" class="panel planner-controls" tabindex="-1">
    <div class="form-grid">
      <CoursePicker v-model="s.preflightId" v-model:search="search" label="调整课程" :courses="courses(s.boardPlanId)" />
      <label>
        目标学期
        <select v-model="targetSemester" aria-label="目标学期">
          <option v-for="i in 8" :key="i" :value="String(i)">第{{ i }}学期</option>
        </select>
      </label>
      <label>
        行课时间
        <select v-model="targetPeriod" aria-label="目标行课时间">
          <option v-for="(v, k) in periods" :key="k" :value="k">{{ v }}</option>
        </select>
      </label>
      <button
        class="primary align-end"
        :disabled="!s.preflightId || s.previewBusy"
        @click="applyTrial"
      >
        应用试调
      </button>
      <button class="secondary align-end" :disabled="!s.moves.length" @click="s.moves = []">撤销全部试调</button>
    </div>
    <div class="toolbar rule-toolbar">
      <label class="inline">
        <input v-model="s.request.allowSameSemesterHalves" type="checkbox" />
        允许同学期上半 → 下半
      </label>
      <span class="small muted">分析规则可切换，具体执行细则待教师确认</span>
      <button class="link push" @click="s.page = 'credits'">选择方向与选修课 →</button>
    </div>
  </section>
  <section class="trial-bar" aria-label="试调结果和快速操作">
    <div class="planner-metrics" :aria-busy="s.previewBusy">
      <article>
        <button @click="jump(s.moves.length ? 'trial-moves' : 'trial-controls')">
          <span>已调整<i>课程</i></span><strong>{{ s.moves.length }}</strong>
        </button>
      </article>
      <article>
        <button @click="jump('trial-findings', 'introduced')">
          <span>新增问题</span>
          <strong :class="{ 'text-danger': s.preview?.introduced.length }">{{ noEdges ? '—' : s.preview?.introduced.length || 0 }}</strong>
        </button>
      </article>
      <article>
        <button @click="jump('trial-findings', 'resolved')">
          <span>已消除<i>问题</i></span>
          <strong class="text-success">{{ noEdges ? '—' : s.preview?.resolved.length || 0 }}</strong>
        </button>
      </article>
      <article>
        <button @click="jump('trial-findings', 'errors')">
          <span><i>试调后</i>规则冲突</span><strong>{{ noEdges ? '—' : errors.length }}</strong>
        </button>
      </article>
      <article>
        <button :disabled="!s.preview" @click="jump('trial-credits')">
          <span>已分配学分</span>
          <strong v-if="s.preview">{{ s.preview.beforeCredits.total }} <small>→</small> {{ s.preview.afterCredits.total }}</strong>
          <strong v-else>—</strong>
        </button>
      </article>
    </div>
    <div class="trial-actions">
      <button class="secondary" @click="jump('trial-controls')">调整位置</button>
      <button class="primary" :disabled="!repairs?.enabled || s.busy || s.previewBusy" @click="repairs.generate()">
        生成修复建议
      </button>
      <button class="secondary" @click="jump('trial-name')">保存方案</button>
    </div>
  </section>
  <details v-if="s.moves.length" id="trial-moves" class="panel" tabindex="-1">
    <summary>已调整的 {{ s.moves.length }} 门课程</summary>
    <div class="toolbar">
      <button v-for="m in s.moves" :key="m.courseId" class="secondary" @click="selectCard(m.courseId); jump('trial-controls')">
        {{ course(m.courseId)?.name }} · 第{{ m.semester }}学期{{ periods[m.period] }}
      </button>
    </div>
  </details>
  <RepairPanel ref="repairs" :error-count="errors.length" @jump="jump" />
  <section class="panel board-panel">
    <div class="section-heading">
      <h2>八学期课程安排</h2>
      <span class="status-pill" :class="{ working: s.previewBusy }">
        {{ s.previewBusy ? '正在重新校验…' : s.previewError ? '校验失败' : '当前结果已更新' }}
      </span>
    </div>
    <div class="preflight-guide">
      <span class="legend-dot green"></span>
      绿色 · 已检查无冲突
      <span class="legend-dot amber"></span>
      黄色 · 需核实
      <span class="legend-dot red"></span>
      红色 · 存在先修冲突
      <span class="legend-dot gray"></span>
      灰色 · 缺少可检查关系
      <span class="push">
        {{
          s.preflightBusy
            ? '正在预检所有位置…'
            : s.preflight
              ? '已选课程，悬停位置查看原因'
              : '点击卡片或选择课程，先查看可考虑位置'
        }}
      </span>
    </div>
    <div class="preflight-detail" aria-live="polite" :aria-busy="s.preflightBusy">
      <template v-if="s.preflight && !s.preflightBusy">
        <p class="small muted preflight-scope">{{ s.preflight.scope }}</p>
        <p v-if="destination" class="placement-result" :class="destination.state">
          当前表单目标：{{ destination.reasons.join(' ') }}
        </p>
      </template>
      <p v-else class="muted">
        {{ s.preflightBusy ? '正在核对所选课程的先修与后续课程…' :
          '全学期表示整学期上课。原文没有注明时间段时，请放在「未注明时间段」栏。' }}
      </p>
    </div>
    <ScheduleBoard
      v-model:search="search"
      :selected-course="s.preflightId"
      :courses="shownCourses"
      :moves="s.moves"
      :selected-ids="selected(s.boardPlanId)"
      :busy="s.previewBusy"
      :preflight="s.preflight"
      :preflight-busy="s.preflightBusy"
      @move="place"
      @select="selectCard"
    />
  </section>
  <section v-if="s.preview" id="trial-credits" class="panel" tabindex="-1">
    <div class="section-heading">
      <h2>试调前后学期学分</h2>
      <span class="small muted">按当前修读选择；区间课程未分配时不计入合计</span>
    </div>
    <div class="table-wrap">
      <table class="compact">
        <thead>
          <tr>
            <th>学期</th>
            <th v-for="i in 8" :key="i">第{{ i }}学期</th>
          </tr>
        </thead>
        <tbody>
          <tr>
            <th>原方案</th>
            <td v-for="c in s.preview.beforeCredits.semesters" :key="c.semester">{{ c.credits }}</td>
          </tr>
          <tr>
            <th>试调后</th>
            <td
              v-for="(c, i) in s.preview.afterCredits.semesters"
              :key="c.semester"
              :class="{ 'changed-cell': c.credits !== s.preview.beforeCredits.semesters[i].credits }"
            >
              {{ c.credits }}
            </td>
          </tr>
        </tbody>
      </table>
    </div>
  </section>
  <div class="two-columns">
    <section id="trial-findings" class="panel" tabindex="-1">
      <div class="section-heading">
        <h2>实时检查结果</h2>
        <select v-model="view" aria-label="试调检查结果类型">
          <option value="introduced">新增问题（{{ s.preview?.introduced.length || 0 }}）</option>
          <option value="resolved">已消除问题（{{ s.preview?.resolved.length || 0 }}）</option>
          <option value="errors">试调后规则冲突（{{ errors.length }}）</option>
          <option value="afterConflicts">试调后全部（{{ s.preview?.afterConflicts.length || 0 }}）</option>
          <option value="beforeConflicts">原方案全部（{{ s.preview?.beforeConflicts.length || 0 }}）</option>
        </select>
      </div>
      <p v-if="!s.preview" class="empty">{{ s.previewBusy ? '正在重新校验…' : '暂时无法显示检查结果，请查看校验提示。' }}</p>
      <p v-else-if="noEdges" class="empty">本版没有已绑定的先修关系，暂时无法检查顺序。</p>
      <p v-else-if="!findings.length" class="empty">当前分类没有检查项。没有新增问题不代表整个安排已完成全面验证。</p>
      <article v-for="f in findings" :key="`${f.id}-${f.severity}`" class="finding">
        <span class="badge" :class="f.severity === 'ERROR' ? 'REMOVED' : 'PENDING'">
          {{ f.severity === 'ERROR' ? '规则冲突' : '时间待核实' }}
        </span>
        <p>{{ f.message }}</p>
        <small>{{ f.source }} {{ f.sourcePage ? `第${f.sourcePage}页` : '' }}</small>
      </article>
    </section>
    <section class="panel">
      <h2>可能受影响的后续课程</h2>
      <p class="small muted">展示每个已调整课程到后续课程的一条最短路径。下游可达与实际顺序冲突分别判断。</p>
      <p v-if="!s.preview?.affected.length" class="empty">调整课程后，这里显示已绑定关系中的下游路径。</p>
      <article v-for="(n, i) in s.preview?.affected || []" :key="`${i}-${n.courseId}`" class="path-card">
        <strong>{{ n.name }}</strong>
        <p class="path">{{ n.pathNames.join(' → ') }}</p>
        <p class="small muted">{{ n.reason }}</p>
        <span v-if="n.orderConflict" class="badge REMOVED">当前存在规则冲突</span>
      </article>
    </section>
  </div>
  <TimetablePanel />
  <section class="panel">
    <div class="section-heading">
      <h2>保存试调方案</h2>
      <span class="small muted">保存调整记录、时间表与规则，载入时基于当前原方案重新计算</span>
    </div>
    <div class="toolbar">
      <input id="trial-name" v-model="name" class="grow" placeholder="例如：Python调整至第2学期下半" aria-label="试调方案名称" />
      <button
        class="primary"
        :disabled="
          !name.trim() ||
          (!s.moves.length && !(s.timetables[s.boardPlanId] || []).length) ||
          s.busy ||
          s.previewBusy ||
          !!s.previewError
        "
        @click="save"
      >
        保存本次试调
      </button>
    </div>
    <div v-if="availableScenarios.length" class="scenario-list">
      <article v-for="item in availableScenarios" :key="item.id">
        <div>
          <strong>{{ item.name }}</strong>
          <small>{{ item.createdAt.replace('T', ' ').slice(0, 19) }}</small>
        </div>
        <button class="secondary" @click="loadScenario(item)">载入</button>
        <button class="ghost danger" :disabled="s.busy" @click="deleteScenario(item)">删除</button>
      </article>
    </div>
  </section>
  <ComparisonPanel @draft="prepareDraft" />
  <TrialDraftDialog v-if="transfer" :source="transfer" @close="transfer = null" />
</template>
