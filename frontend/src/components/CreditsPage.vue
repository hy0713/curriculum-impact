<script setup>
import { computed } from 'vue'
import { s, courses, course, selected, toggleGroup, activePlans, coursePlans, canCompare } from '../store'
import { allowedCreditSemesters, allocationCourses } from '../credits'
import Chart from './Chart.vue'
const indexed = computed(
  () =>
    new Map(
      activePlans.value.map((p) => [
        p.id,
        Map.groupBy(
          courses(p.id).filter((c) => c.included && c.selectionGroup !== 'REQUIRED'),
          (c) => c.selectionGroup,
        ),
      ]),
    ),
)
const groups = (plan) => [...indexed.value.get(plan).keys()]
const groupCourses = (plan, group) => indexed.value.get(plan).get(group)
const groupName = (id, year) =>
  year === 'ELE-2018' && ['DIR_1', 'DIR_2'].includes(id)
    ? '方向' + id.at(-1) + '必修'
    : {
        DIR_ANTENNA: '天线方向选修',
        DIR_CIRCUIT: '电路方向选修',
        DIR_1: '方向1 · 数据科学',
        DIR_2: year === '2022' ? '方向2 · 计算机体系结构' : '方向2 · 计算机系统',
        DIR_3: year === '2022' ? '方向3 · 图形图像' : '方向3 · 软件开发',
        DIR_4: year === '2022' ? '方向4 · 应用系统研发' : '方向4 · 图形图像',
        ELECTIVE: year.startsWith('EIS-') ? '专业任选' : '其他选修',
        PROFESSIONAL_ELECTIVE: '专业课程选修',
        ELECTIVE_INNOVATION: '创新创业选修',
        ELECTIVE_REQUIRED: '专业限选',
        SPECIAL_SYSTEM: '专业特色 · 系统研发',
        SPECIAL_VISION: '专业特色 · 智能视觉',
        CROSS: '交叉融合',
      }[id] || id
const summary = (plan) => (plan === s.request.oldPlanId ? s.analysis?.oldCredits : s.analysis?.newCredits)
const pending = (plan) =>
  Number((summary(plan)?.unallocatedIds || []).reduce((n, id) => n + Number(course(id)?.credits || 0), 0).toFixed(2))
const allocatable = (plan) => allocationCourses(courses(plan), selected(plan))
const effective = (c) => s.request.semesterOverrides[c.id] ?? c.creditSemester ?? null
function allocate(id, value) {
  if (value) s.request.semesterOverrides[id] = Number(value)
  else delete s.request.semesterOverrides[id]
}
function toggle(plan, id, on) {
  const ids = selected(plan).filter((x) => x !== id)
  if (on) ids.push(id)
  if (plan === s.request.oldPlanId) s.request.oldSelectedIds = ids
  else s.request.newSelectedIds = ids
}
const partlySelected = (plan, g) => {
  const items = groupCourses(plan, g)
  const count = items.filter((c) => selected(plan).includes(c.id)).length
  return count > 0 && count < items.length
}
const option = computed(() => ({
  animation: false,
  color: ['#aac5f5', '#2766d9'],
  tooltip: { trigger: 'axis', renderMode: 'richText' },
  legend: { bottom: 0 },
  grid: { left: 45, right: 20, top: 20, bottom: 60 },
  xAxis: {
    type: 'category',
    data: Array.from({ length: 8 }, (_, i) => `第${i + 1}学期`),
    axisLine: { lineStyle: { color: '#d9e2ec' } },
    axisTick: { show: false },
  },
  yAxis: { type: 'value', name: '学分', splitLine: { lineStyle: { color: '#edf1f5' } } },
  series: coursePlans.value.map((plan) => ({
    name: plan.versionLabel + '版',
    type: 'bar',
    data: summary(plan.id)?.semesters.map((term) => term.credits) || [],
    barMaxWidth: 30,
    itemStyle: { borderRadius: [4, 4, 0, 0] },
  })),
}))
</script>
<template>
  <div class="page-title">
    <div>
      <span class="eyebrow">SEMESTER CREDIT LOAD</span>
      <h1>{{ canCompare ? '学期学分对比' : '学期学分' }}</h1>
      <p>按培养方案与下方修读选择统计；必修直接计入，方向和选修按选择计入。</p>
    </div>
    <span class="status-pill" :class="{ working: s.analysisBusy }" role="status">
      {{ s.analysisBusy ? '正在重新统计…' : s.analysisError ? '统计失败' : '统计已更新' }}
    </span>
  </div>
  <section class="panel credit-results" :aria-busy="s.analysisBusy" :class="{ 'credit-updating': s.analysisBusy }">
    <div class="section-heading">
      <h2>当前修读选择下的学期负担</h2>
      <span class="muted">图表和学期表均为已分配学分</span>
    </div>
    <Chart :option="option" label="培养方案学期学分柱状图" />
    <div class="table-wrap">
      <table class="compact credit-summary-table">
        <thead>
          <tr>
            <th>版本 / 学期</th>
            <th v-for="i in 8" :key="i">{{ i }}</th>
            <th>已分配</th>
            <th>未分配</th>
            <th>纳入范围合计</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="p in activePlans" :key="p.id" :data-plan="p.id">
            <th>{{ p.versionLabel }}</th>
            <td v-for="i in 8" :key="i">{{ summary(p.id)?.semesters[i - 1]?.credits ?? '—' }}</td>
            <td class="credit-assigned">{{ summary(p.id)?.total ?? '—' }}</td>
            <td class="credit-pending">{{ summary(p.id) ? pending(p.id) : '—' }}</td>
            <td class="credit-in-scope">
              {{ summary(p.id) ? Number((Number(summary(p.id).total) + pending(p.id)).toFixed(2)) : '—' }}
            </td>
          </tr>
        </tbody>
      </table>
    </div>
    <p class="small muted">
      纳入范围合计 = 已分配 + 未分配。未勾选选修与排除模块不在其中；该数值不等同于毕业要求学分。
    </p>
    <p v-if="!s.analysis && !s.analysisBusy && !s.error" role="alert" class="notice error">
      {{ s.analysisError || '当前统计未成功，请刷新后重试。' }} 此处不显示上一次结果。
    </p>
  </section>
  <div class="two-columns">
    <section v-for="p in activePlans" :key="p.id" class="panel credit-plan" :data-plan="p.id">
      <h2>{{ p.versionLabel }}版 · 修读范围</h2>
      <p class="small muted">{{ p.directionRule }}</p>
      <p v-for="warning in summary(p.id)?.warnings || []" :key="warning" class="notice small">{{ warning }}</p>
      <details v-for="g in groups(p.id)" :key="g" class="selection-group" :open="g.startsWith('DIR_')">
        <summary>
          {{ groupName(g, p.id) }}
          <label class="inline" @click.stop>
            <input
              type="checkbox"
              :checked="groupCourses(p.id, g).every((c) => selected(p.id).includes(c.id))"
              :indeterminate="partlySelected(p.id, g)"
              :aria-label="`${p.id}版${groupName(g, p.id)}整组选择`"
              @change="toggleGroup(p.id, g, $event.target.checked)"
            />
            整组选择
          </label>
        </summary>
        <label v-for="c in groupCourses(p.id, g)" :key="c.id" class="course-check">
          <input
            type="checkbox"
            :checked="selected(p.id).includes(c.id)"
            :aria-label="`${p.id}版选择${c.name}`"
            @change="toggle(p.id, c.id, $event.target.checked)"
          />
          <span>
            {{ c.name }}
            <small>第{{ c.semester || '?' }}学期</small>
          </span>
          <b>{{ c.credits }}</b>
        </label>
      </details>
      <div v-if="allocatable(p.id).length" class="allocation-list">
        <h3>学分归属学期</h3>
        <p class="small muted">只提供原文允许的学期，已分配的课程可继续修改或恢复默认。此处不改变开课时间。</p>
        <label v-for="c in allocatable(p.id)" :key="c.id" :data-course-id="c.id">
          {{ c.name }}
          <small>
            原文{{ c.semester ? `第${c.semester}学期` : '未注明学期' }} · {{ c.credits }}学分 ·
            {{ effective(c) ? `当前计入第${effective(c)}学期` : '尚未分配' }}
          </small>
          <select
            :value="s.request.semesterOverrides[c.id] ?? ''"
            :aria-label="`${p.id}版${c.name}学分归属学期`"
            @change="allocate(c.id, $event.target.value)"
          >
            <option value="">{{ c.creditSemester ? `默认归属：第${c.creditSemester}学期` : '暂不分配' }}</option>
            <option v-for="i in allowedCreditSemesters(c)" :key="i" :value="i">第{{ i }}学期</option>
          </select>
        </label>
      </div>
      <details v-if="summary(p.id)" class="credit-detail">
        <summary>查看逐学期计分明细</summary>
        <div v-for="term in summary(p.id).semesters" :key="term.semester" class="credit-term-detail">
          <strong>第{{ term.semester }}学期 · {{ term.credits }}学分</strong>
          <p v-if="!term.courseIds.length" class="small muted">暂无计分课程</p>
          <div v-for="id in term.courseIds" :key="id">
            <span>{{ course(id)?.name }}</span>
            <b>{{ course(id)?.credits }}</b>
          </div>
        </div>
      </details>
      <p class="small muted">排除模块 {{ summary(p.id)?.excludedIds.length || 0 }} 门；统计结果不是毕业资格审核。</p>
    </section>
  </div>
</template>
