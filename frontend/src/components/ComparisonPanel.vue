<script setup>
import { computed, ref, watch } from 'vue'
import { api, downloadReport } from '../api'
import { s, action, compareRequest } from '../store'
import Chart from './Chart.vue'
const emit = defineEmits(['draft'])
const chosen = ref([])
const scenarios = computed(() => s.scenarios.filter((x) => x.planId === s.boardPlanId))
watch(
  () => s.boardPlanId,
  () => {
    chosen.value = []
    s.comparison = null
  },
)
watch(
  () => s.scenarios,
  () => {
    chosen.value = chosen.value.filter((id) => scenarios.value.some((x) => x.id === id))
    s.comparison = null
  },
)
watch(chosen, () => (s.comparison = null), { deep: true })
watch(
  () => s.refreshVersion,
  () => (s.comparison = null),
)
async function compare() {
  await action(async () => {
    const input = compareRequest([...chosen.value]),
      key = JSON.stringify([input, s.refreshVersion])
    const current = () => JSON.stringify([compareRequest(chosen.value), s.refreshVersion]) === key
    try {
      const result = await api('/scenarios/compare', input)
      if (current()) s.comparison = result
    } catch (e) {
      if (current()) throw e
    }
  })
}
const columns = computed(() => s.comparison?.scenarios || [])
const rows = [
  ['调整课程数', 'movedCourses'],
  ['新增明确冲突', 'introducedErrors'],
  ['消除明确冲突', 'resolvedErrors'],
  ['待核实项', 'reviewCount'],
  ['非强制时间提醒', 'reminderCount'],
  ['最高学期学分', 'maximumCredits'],
  ['学分标准差', 'creditDeviation'],
  ['未分配课程数', 'unallocatedCount'],
]
const option = computed(() => ({
  color: ['#b2c1d2', '#2766d9', '#7364d9', '#d8a460'],
  tooltip: { trigger: 'axis', renderMode: 'richText' },
  legend: { bottom: 0 },
  grid: { left: 45, right: 15, top: 25, bottom: 65 },
  xAxis: { type: 'category', data: Array.from({ length: 8 }, (_, i) => `第${i + 1}学期`) },
  yAxis: { type: 'value', name: '学分', splitLine: { lineStyle: { color: '#edf1f5' } } },
  series: columns.value.map((c) => ({
    name: c.name,
    type: 'bar',
    barMaxWidth: 24,
    data: c.semesters.map((x) => x.credits),
  })),
}))
</script>
<template>
  <section class="panel comparison-panel">
    <div class="section-heading">
      <div>
        <h2>多套试调方案并排比较</h2>
        <p class="small muted">选择1—3套同版试调，与原方案使用相同选课范围、时间表和检查规则比较。</p>
      </div>
      <button class="primary" :disabled="!chosen.length || chosen.length > 3 || s.busy" @click="compare">
        并排比较所选方案
      </button>
    </div>
    <p v-if="!scenarios.length" class="empty">先保存一套或多套试调方案，再在这里比较。</p>
    <div class="comparison-choices">
      <label v-for="item in scenarios" :key="item.id" class="inline">
        <input
          v-model="chosen"
          type="checkbox"
          :value="item.id"
          :disabled="!chosen.includes(item.id) && chosen.length >= 3"
        />
        {{ item.name }}
      </label>
    </div>
    <template v-if="s.comparison">
      <div class="section-heading">
        <span class="small muted">共同数据标记 {{ s.comparison.dataFingerprint }}</span>
        <button
          class="secondary"
          @click="action(() => downloadReport(compareRequest(chosen), null, 'comparison'), '方案比较报告已导出')"
        >
          导出方案比较报告
        </button>
      </div>
      <p class="small muted">
        {{ s.request.allowSameSemesterHalves ? '允许同学期上半 → 下半' : '先修必须安排在更早学期' }}
        · 共检查 {{ s.comparison.coverage.boundEdges }} 条已绑定关系。创建草稿时使用本次比较的共同选课和归属。
      </p>
      <p v-if="!s.comparison.coverage.boundEdges" class="notice">缺少可检查关系，零项冲突无法说明顺序合理。</p>
      <div class="table-wrap">
        <table class="compact comparison-table">
          <thead>
            <tr>
              <th>指标</th>
              <th v-for="c in columns" :key="c.id">{{ c.name }}</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="[label, field] in rows" :key="field">
              <th>{{ label }}</th>
              <td v-for="c in columns" :key="c.id">
                {{ !s.comparison.coverage.boundEdges && ['introducedErrors','resolvedErrors','reviewCount'].includes(field)
                  ? '—' : c[field] }}
              </td>
            </tr>
          </tbody>
          <tfoot>
            <tr>
              <th>下一步</th>
              <td>原方案</td>
              <td v-for="c in columns.slice(1)" :key="c.id">
                <button class="link" :aria-label="`将${c.name}转为修订草稿`" :disabled="s.busy" @click="emit('draft', c)">
                  转为修订草稿
                </button>
              </td>
            </tr>
          </tfoot>
        </table>
      </div>
      <Chart :option="option" label="原方案与多套试调方案的学期学分对比" />
      <div class="small muted">
        <p v-for="rule in s.comparison.rules" :key="rule">{{ rule }}</p>
      </div>
    </template>
  </section>
</template>
