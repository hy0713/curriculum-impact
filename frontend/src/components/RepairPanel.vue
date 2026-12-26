<script setup>
import { ref, computed, watch, onUnmounted } from 'vue'
import { s, course, repair, notify, discardRepairs } from '../store'
import { periods } from '../domain'
const keep = ref(true),
  maxExtra = ref(1)
const enabled = computed(() => s.preflightId && s.preview?.introduced.some((x) => x.severity === 'ERROR'))
watch([keep, maxExtra], discardRepairs, { flush: 'sync' })
onUnmounted(discardRepairs)
const restored = (fix) => s.moves.filter((m) => !fix.moves.some((next) => next.courseId === m.courseId))
function apply(fix) {
  s.moves = fix.moves.map((x) => ({ ...x }))
  notify('已采用候选调整，请查看重新计算的校验结果；原方案未改变')
}
</script>
<template>
  <section class="panel repair-panel">
    <div class="section-heading">
      <div>
        <h2>有限范围修复建议</h2>
        <p class="small muted">针对本次新增的明确先修冲突寻找候选调整；时间重叠只提醒，不作为必须修复的条件。</p>
      </div>
      <button class="primary" :disabled="!enabled || s.busy || s.previewBusy" @click="repair(keep, Number(maxExtra))">
        生成修复建议
      </button>
    </div>
    <div class="toolbar">
      <label class="inline">
        <input v-model="keep" type="checkbox" />
        保留所选课程 {{ course(s.preflightId)?.name || '（尚未选择）' }} 的当前位置
      </label>
      <label class="inline">
        最多额外调整
        <select v-model="maxExtra" aria-label="最多额外调整课程">
          <option :value="1">1门课</option>
          <option :value="2">2门课</option>
        </select>
      </label>
    </div>
    <p v-if="!enabled && !s.repairs" class="small muted">选中已试调课程，并出现新增的明确先修冲突后可生成建议。</p>
    <template v-if="s.repairs">
      <p class="notice info small">{{ s.repairs.scope }} 已评估 {{ s.repairs.evaluated }} 个候选。</p>
      <p v-if="!s.repairs.suggestions.length" class="empty">
        在本次搜索范围内未找到可验证的修复方案，可扩大到2门课或调整保留选项；不代表不存在其他方案。
      </p>
      <div class="repair-options">
        <article v-for="(fix, index) in s.repairs.suggestions" :key="fix.id" class="repair-card">
          <div class="section-heading">
            <h3>候选 {{ index + 1 }}</h3>
            <span class="badge UNCHANGED">额外 {{ fix.additionalCourses }} 门</span>
          </div>
          <p v-for="m in fix.moves" :key="m.courseId" class="small">
            {{ course(m.courseId)?.name }} → 第{{ m.semester }}学期 · {{ periods[m.period] }}
          </p>
          <p v-for="m in restored(fix)" :key="'undo-' + m.courseId" class="small text-danger">
            撤回「{{ course(m.courseId)?.name }}」的试调，恢复原方案位置
          </p>
          <p class="small muted">{{ fix.explanation }}</p>
          <small>
            累计位移 {{ fix.displacement }}（原文可选学期最近距离＋已知时间段差0.5） · 待核实 {{ fix.reviewCount }} ·
            非强制提醒 {{ fix.reminderCount }}
          </small>
          <button class="secondary" :disabled="s.busy || s.previewBusy" @click="apply(fix)">采用候选 {{ index + 1 }}</button>
        </article>
      </div>
    </template>
  </section>
</template>
