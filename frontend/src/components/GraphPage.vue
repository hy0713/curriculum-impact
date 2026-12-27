<script setup>
import { computed, nextTick, ref, watch } from 'vue'
import { s, courses, chooseCourse, coursePlans } from '../store'
import { graphOption, matchesCourse, searchKey } from '../domain'
import Chart from './Chart.vue'
import ImpactPanel from './ImpactPanel.vue'
const onlyRelated = ref(true),
  showIsolated = ref(false)
const graphPlanId = computed({
  get: () => (courses(s.planId).length ? s.planId : coursePlans.value.at(-1)?.id),
  set: (id) => {
    s.planId = id
  },
})
const edges = computed(() => s.workspace.prerequisites.filter((p) => p.planId === graphPlanId.value))
const roots = computed(() => {
  const change = s.analysis?.changes.find((c) => [...c.oldCourses, ...c.newCourses].some((x) => x.id === s.focusId))
  return change
    ? [...change.oldCourses, ...change.newCourses].filter((c) => c.planId === graphPlanId.value).map((c) => c.id)
    : [s.focusId]
})
const shown = computed(() => {
  const list = courses(graphPlanId.value)
  if (!onlyRelated.value || !s.impact) {
    if (showIsolated.value) return list
    const linked = new Set(
      edges.value.filter((e) => e.enabled && e.fromId && e.toId).flatMap((e) => [e.fromId, e.toId]),
    )
    return list.filter((c) => linked.has(c.id))
  }
  const paths = new Set([...s.impact.oldImpact, ...s.impact.newImpact].flatMap((n) => n.pathIds))
  return list.filter((c) => paths.has(c.id) || roots.value.includes(c.id))
})
const search = ref('')
const listOpen = ref(false)
const roam = ref(window.matchMedia('(pointer: fine)').matches)
const viewport = ref(null)
const resetKey = ref(0)
const option = computed(() => graphOption(shown.value, edges.value, roots.value, roam.value))
const chartSize = computed(() => {
  const { width, height } = option.value.series[0]
  return { minWidth: width + 128 + 'px', minHeight: height + 100 + 'px' }
})
const matches = computed(() => {
  const query = searchKey(search.value)
  return shown.value.filter((c) => matchesCourse(c, query))
})
function clearSearch() {
  search.value = ''
  listOpen.value = false
}
watch(graphPlanId, clearSearch)
watch(shown, () => viewport.value?.scrollTo(0, 0), { flush: 'post' })
async function selectCourse(id) {
  clearSearch()
  await chooseCourse(id)
  await nextTick()
  if (s.focusId === id) document.getElementById('impact-panel')?.focus()
}
function resetView() {
  resetKey.value++
  viewport.value.scrollTo(0, 0)
}
const conflicts = computed(
  () => (graphPlanId.value === s.request.oldPlanId ? s.analysis?.oldConflicts : s.analysis?.newConflicts) || [],
)
</script>
<template>
  <div class="page-title">
    <div>
      <span class="eyebrow">PREREQUISITE NETWORK</span>
      <h1>先修关系与顺序检查</h1>
      <p>箭头由先修课指向后续课。点击节点或从课程列表选择，查看关联路径。</p>
    </div>
    <select v-model="graphPlanId" aria-label="关系图版本">
      <option v-for="p in coursePlans" :key="p.id" :value="p.id">{{ p.name }}</option>
    </select>
  </div>
  <div class="content-with-aside" :class="{ 'has-aside': s.impact }">
    <section class="panel">
      <div class="toolbar">
        <span class="small muted" aria-label="关系图课程数量">{{ shown.length }}门课程</span>
        <span class="graph-key"><i class="legend-dot blue"></i>上半学期</span>
        <span class="graph-key"><i class="legend-dot violet"></i>下半学期</span>
        <span class="graph-key"><i class="legend-dot full"></i>全学期</span>
        <span class="graph-key"><i class="legend-dot gray"></i>时间段未注明</span>
        <label class="inline push">
          <input v-model="showIsolated" type="checkbox" />
          显示无先修关系的课程
        </label>
        <label class="inline">
          <input v-model="onlyRelated" type="checkbox" />
          仅看所选课程关联范围
        </label>
      </div>
      <template v-if="shown.length">
        <div class="toolbar graph-controls">
          <input v-model="search" type="search" class="grow" aria-label="搜索图中课程" placeholder="搜索图中课程名称或代码"
            @input="listOpen = true" @keydown.esc="clearSearch"
            @keydown.enter.prevent="!$event.isComposing && matches.length === 1 && selectCourse(matches[0].id)" />
          <button class="secondary" :aria-expanded="listOpen" @click="listOpen = !listOpen">
            {{ listOpen ? '收起列表' : '课程列表' }}（{{ matches.length }}）
          </button>
          <label class="inline"><input v-model="roam" type="checkbox" aria-label="图内缩放与拖动" />缩放拖动</label>
          <button class="secondary" @click="resetView" aria-label="还原视图">复位</button>
        </div>
        <div v-if="listOpen" class="graph-list" role="group" aria-label="图中课程列表">
          <button v-for="c in matches" :key="c.id" :aria-pressed="roots.includes(c.id)" @click="selectCourse(c.id)">
            <strong>{{ c.name }}</strong>
            <small>{{ c.code || c.id }} · {{ c.semester ? '第' + c.semester + '学期' : '学期未定' }}</small>
          </button>
          <p v-if="!matches.length" class="muted">当前图中未找到课程，请检查上方的显示范围或关键词。</p>
        </div>
        <p class="small muted">横向滚动查看各学期。{{ roam ? '滚轮缩放，拖动画布。' : '可滑动图表，或用方向键滚动。' }}</p>
        <div ref="viewport" class="graph-viewport" role="region" tabindex="0" aria-label="先修图滚动区域">
          <Chart :key="resetKey" class="graph-chart" :style="chartSize" :option="option" label="课程先修关系有向图" @course="selectCourse" />
        </div>
      </template>
      <p v-else class="empty">
        {{ s.impact && onlyRelated ? '本版没有所选课程的已绑定路径，可取消范围筛选。'
          : '没有可绘制的已绑定关系。勾选“显示无先修关系的课程”可查看全部课程。' }}
      </p>
      <p class="small muted">
        {{ edges.filter((e) => e.enabled && e.fromId && e.toId).length }} 条已绑定关系；{{
          edges.filter((e) => e.enabled && (!e.fromId || !e.toId)).length
        }}
        条待绑定。位置按开课学期分列；未记录的关系不能据此判定不存在。
      </p>
    </section>
    <ImpactPanel />
  </div>
  <section class="panel">
    <div class="section-heading">
      <h2>
        当前版本检查结果
        <span class="muted">{{ conflicts.length }} 条</span>
      </h2>
      <label class="inline">
        <input v-model="s.request.allowSameSemesterHalves" type="checkbox" />
        允许同学期上半 → 下半
      </label>
    </div>
    <p class="small muted">
      此规则可切换，尚非教师确认的执行细则。结果仅说明当前规则下的安排，不能直接断言原方案存在教学错误。
    </p>
    <div class="table-wrap">
      <table>
        <thead>
          <tr>
            <th>类型 / 级别</th>
            <th>检查说明</th>
            <th>依据</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="c in conflicts" :key="`${c.id}-${c.kind}`">
            <td>
              <span class="badge" :class="c.severity === 'ERROR' ? 'REMOVED' : 'PENDING'">
                {{ c.kind === 'CYCLE' ? '关系成环' : c.severity === 'ERROR' ? '顺序冲突' : '待核实' }}
              </span>
            </td>
            <td>{{ c.message }}</td>
            <td>
              {{ c.source }}
              <small v-if="c.sourcePage">PDF第{{ c.sourcePage }}页</small>
            </td>
          </tr>
        </tbody>
      </table>
      <p v-if="!conflicts.length" class="empty">
        {{ edges.some((e) => e.enabled && e.fromId && e.toId)
          ? '已绑定关系中未发现当前规则下的问题。' : '此版本暂无可供检查的先修关系。' }}
      </p>
    </div>
  </section>
</template>
<style scoped>
.graph-viewport { overflow:auto; max-height:68dvh; border:1px solid var(--line); border-radius:10px }
.graph-controls { gap:8px }
.graph-key { display:inline-flex; align-items:center; gap:5px }
.graph-chart { height:clamp(240px,42vh,440px); background:radial-gradient(#dfe7f6 1px,transparent 1px) 0 0/18px 18px }
.graph-list { display:grid; grid-template-columns:repeat(auto-fit,minmax(min(220px,100%),1fr)); gap:6px; max-height:36dvh; overflow:auto; padding:4px }
.graph-list button { display:block; text-align:left; padding:8px 12px; border-radius:8px; min-height:48px; background:var(--soft); overflow-wrap:anywhere }
.graph-list button:hover,.graph-list button[aria-pressed=true] { background:#e7efff; color:var(--blue) }
</style>
