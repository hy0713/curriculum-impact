<script setup>
import { computed, onMounted, ref } from 'vue'
import { api } from '../api'
import { s, action, course, notify, refresh } from '../store'
import { periods } from '../domain'

const props = defineProps({ source: { type: Object, required: true } })
const emit = defineEmits(['close'])
const dialog = ref(null)
const saving = ref(false)
const error = ref('')
const { request, planVersion, label } = props.source
const name = ref((label + ' · 修订草稿').slice(0, 200))
const allocations = computed(() => Object.entries(request.semesterOverrides))
const movedTerm = (id) => request.moves.find(m => m.courseId === id)?.semester
const time = (c) => (c.semester ? '第' + c.semester + '学期' : '学期未定') + ' · ' + periods[c.period]

async function create() {
  if (saving.value) return
  saving.value = true
  error.value = ''
  try {
    const result = await api('/revisions/from-trial', { name: name.value.trim(), planVersion, request })
    s.openRevisionId = result.entry.id
    s.page = 'revision'
    notify('已创建独立修订草稿，原方案和试调均已保留')
  } catch (e) {
    error.value = e.message
  } finally {
    saving.value = false
  }
}
function reload() {
  emit('close')
  action(refresh, '已刷新原方案，请重新核对试调或比较结果')
}
onMounted(() => dialog.value.showModal())
</script>

<template>
  <dialog ref="dialog" aria-labelledby="transfer-title" class="panel modal" @cancel.prevent="!saving && emit('close')">
    <form @submit.prevent="create">
      <div class="section-heading">
        <h2 id="transfer-title">从试调创建修订草稿</h2>
        <button type="button" class="ghost" :disabled="saving" @click="emit('close')">关闭</button>
      </div>
      <p class="origin">{{ label }}</p>
      <p class="small muted">{{ request.planId }} 版 · 原方案数据标记 {{ planVersion }}</p>
      <label>
        修订方案名称
        <input v-model="name" required maxlength="200" autofocus :disabled="saving" />
      </label>
      <h3>课程调整（{{ request.moves.length }} 门）</h3>
      <div v-if="request.moves.length" class="table-wrap">
        <table class="compact">
          <thead><tr><th>课程</th><th>原方案</th><th>修订草稿</th></tr></thead>
          <tbody>
            <tr v-for="m in request.moves" :key="m.courseId">
              <td>{{ course(m.courseId)?.name || m.courseId }}</td>
              <td>{{ course(m.courseId) ? time(course(m.courseId)) : '请刷新核对' }}</td>
              <td>{{ time(m) }}</td>
            </tr>
          </tbody>
        </table>
      </div>
      <p v-else class="muted">当前没有有效的位置调整，将沿用本次选课和学分设置。</p>
      <h3>随草稿保存的设置</h3>
      <p>先修顺序　{{ request.allowSameSemesterHalves ? '允许同学期上半 → 下半' : '先修必须安排在更早学期' }}</p>
      <p>方向与选修　{{ request.selectedIds.map((id) => course(id)?.name || id).join('、') || '未选择' }}</p>
      <p v-if="!allocations.length">学分归属　按原方案，移动课程计入目标学期</p>
      <template v-else>
        <p>手动学分归属（已移动的课程按目标学期计分）</p>
        <ul>
          <li v-for="[id, term] in allocations" :key="id">
            {{ course(id)?.name || id }} · 第{{ term }}学期
            <template v-if="movedTerm(id) && movedTerm(id) !== String(term)"> → 试调后第{{ movedTerm(id) }}学期</template>
          </li>
        </ul>
      </template>
      <p class="notice info small">
        保留原方案和先修关系。个人课表与重修提醒仅用于试调，不写入培养方案。创建后仍需复核并处理阻止定版的问题。
      </p>
      <p v-if="error" class="notice error" role="alert">{{ error }}</p>
      <div class="modal-actions">
        <button class="secondary" type="button" :disabled="saving" @click="emit('close')">取消</button>
        <button v-if="error" class="secondary" type="button" :disabled="saving" @click="reload">刷新并重新核对</button>
        <button class="primary" :disabled="saving || !name.trim()">{{ saving ? '正在创建…' : '确认创建并打开' }}</button>
      </div>
    </form>
  </dialog>
</template>

<style scoped>
dialog { color:var(--ink); width:min(690px,94vw); max-height:88dvh }
dialog::backdrop { background:#10254566 }
.origin { font-size:17px; color:#194eae; font-weight:600 }
label, h3 { margin-top:18px }
.table-wrap { max-height:25vh }
.modal-actions { margin-bottom:0 }
</style>
