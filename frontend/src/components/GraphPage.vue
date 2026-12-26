<script setup>
import { computed, ref } from 'vue'
import { s, courses, chooseCourse, coursePlans } from '../store'
import { graphOption } from '../domain'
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
const option = computed(() => graphOption(shown.value, edges.value, roots.value))
const conflicts = computed(
  () => (graphPlanId.value === s.request.oldPlanId ? s.analysis?.oldConflicts : s.analysis?.newConflicts) || [],
)
</script>
<template>
  <div class="page-title">
    <div>
      <span class="eyebrow">PREREQUISITE NETWORK</span>
      <h1>先修关系与顺序检查</h1>
      <p>箭头由先修课指向后续课。点击节点查看关联路径，滚轮缩放，拖动画布。</p>
    </div>
    <select v-model="graphPlanId" aria-label="关系图版本">
      <option v-for="p in coursePlans" :key="p.id" :value="p.id">{{ p.name }}</option>
    </select>
  </div>
  <div class="content-with-aside" :class="{ 'has-aside': s.impact }">
    <section class="panel">
      <div class="toolbar">
        <span class="small muted" aria-label="关系图课程数量">{{ shown.length }}门课程</span>
        <span class="legend-dot blue"></span>
        <span>上半学期</span>
        <span class="legend-dot violet"></span>
        <span>下半学期</span>
        <span class="legend-dot full"></span>
        <span>全学期</span>
        <span class="legend-dot gray"></span>
        <span>时间段未注明</span>
        <label class="inline push">
          <input v-model="showIsolated" type="checkbox" />
          显示无先修关系的课程
        </label>
        <label class="inline">
          <input v-model="onlyRelated" type="checkbox" />
          仅看所选课程关联范围
        </label>
      </div>
      <Chart v-if="shown.length" class="graph-chart" :option="option" label="课程先修关系有向图" @course="chooseCourse" />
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
