<script setup>
import { ref, computed, watch, onUnmounted } from 'vue'
import { s, course, repair, discardRepairs, trialKey } from '../store'
import { periods } from '../domain'
const props = defineProps({ errorCount: Number })
const emit = defineEmits(['jump'])
const keep = ref(true),
  maxExtra = ref(1)
const before = ref(null)
const expanded = ref(false)
const conflict = computed(() => s.preview?.introduced.find((x) => x.severity === 'ERROR'))
const enabled = computed(() => !!s.preflightId && !!conflict.value)
const suggestions = computed(() => s.repairs?.suggestions || [])
async function generate() {
  expanded.value = false
  await repair(keep.value, Number(maxExtra.value))
  if (s.repairs) emit('jump', 'trial-repair')
}
defineExpose({ enabled, generate })
watch([keep, maxExtra], discardRepairs, { flush: 'sync' })
watch([trialKey, () => s.refreshVersion], () => (before.value = null), { flush: 'sync' })
onUnmounted(discardRepairs)
const restored = (fix) => s.moves.filter((m) => !fix.moves.some((next) => next.courseId === m.courseId))
function apply(fix, index) {
  const previous = { index, introduced: s.preview.introduced.length, errors: props.errorCount }
  s.moves = fix.moves.map((x) => ({ ...x }))
  before.value = previous
  emit('jump', 'trial-repair')
}
</script>
<template>
  <section v-if="conflict || before" id="trial-repair" class="panel repair-panel" tabindex="-1">
    <div v-if="before" class="notice repair-result" role="status">
      <strong>已采用候选 {{ before.index }}，原方案未改变</strong>
      <span v-if="s.previewBusy">正在重新校验…</span>
      <span v-else-if="!s.preview">校验未完成，请检查错误提示。</span>
      <template v-else>
        <span>新增问题 {{ before.introduced }} → {{ s.preview.introduced.length }}</span>
        <span>规则冲突 {{ before.errors }} → {{ errorCount }}</span>
        <button v-if="errorCount" class="link" @click="emit('jump', 'trial-findings', 'errors')">查看剩余冲突</button>
        <button class="link" @click="emit('jump', 'trial-name')">去保存</button>
      </template>
    </div>
    <template v-if="conflict">
      <div class="section-heading">
        <h2>有限范围修复建议</h2>
        <button class="link" @click="emit('jump', 'trial-findings', 'introduced')">查看新增问题</button>
      </div>
      <p class="small muted">{{ conflict.message }}</p>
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
      <p v-if="!s.repairs" class="small muted">
        {{ enabled ? '可用上方「生成修复建议」查找候选调整。时间重叠仅作提醒。' : '请先选择要调整的课程。' }}
      </p>
      <template v-if="s.repairs">
        <p class="notice info small">{{ s.repairs.scope }} 已评估 {{ s.repairs.evaluated }} 个候选。</p>
        <p v-if="!suggestions.length" class="empty">
          在本次搜索范围内未找到可验证的修复方案，可扩大到2门课或调整保留选项；不代表不存在其他方案。
        </p>
        <div class="repair-options">
          <article v-for="(fix, index) in expanded ? suggestions : suggestions.slice(0, 3)" :key="fix.id" class="repair-card">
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
            <button class="secondary" :disabled="s.busy || s.previewBusy" @click="apply(fix, index + 1)">采用候选 {{ index + 1 }}</button>
          </article>
        </div>
        <button v-if="suggestions.length > 3" class="link" :aria-expanded="expanded" @click="expanded = !expanded">
          {{ expanded ? '收起更多候选' : '查看其余 ' + (suggestions.length - 3) + ' 个候选' }}
        </button>
      </template>
    </template>
  </section>
</template>
