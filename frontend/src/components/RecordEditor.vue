<script setup>
import { computed } from 'vue'
import { periods, semesterInput } from '../domain'
import AppDialog from './AppDialog.vue'
import CoursePicker from './CoursePicker.vue'

const props = defineProps({
  item: Object,
  courses: Array,
  revision: Boolean,
  busy: Boolean,
  error: String,
  fresh: Boolean,
})
const emit = defineEmits(['save', 'close'])
const course = computed(() => 'credits' in props.item)
const noun = computed(() => (course.value ? '课程' : '先修关系'))
const semester = computed(() => semesterInput(props.item.semester))
const groups = computed(() => new Set(['REQUIRED', 'ELECTIVE', ...props.courses.map((c) => c.selectionGroup)]))
const names = computed(() => new Map(props.courses.map((c) => [c.id, c.name])))
function bind(side, id) {
  props.item[side + 'Id'] = id || null
  if (props.revision && id) props.item[side + 'Name'] = names.value.get(id)
}
function submit() {
  const data = { ...props.item }
  if (course.value) {
    data.semester = semester.value
    if (data.creditSemester === '') data.creditSemester = null
  }
  emit('save', data)
}
</script>
<template>
  <AppDialog v-slot="{ close }" :label="(revision ? '修订' : '编辑') + noun" :draft="item" :busy="busy" @close="emit('close')">
    <div class="section-heading">
      <h2>{{ fresh ? '新增' : '编辑' }}{{ noun }}</h2>
      <button class="ghost" :disabled="busy" @click="close">关闭</button>
    </div>
    <form @submit.prevent="submit">
      <div class="form-grid modal-fields" :inert="busy">
        <template v-if="course">
          <label>
            课程名称
            <input v-model.trim="item.name" required maxlength="200" autofocus />
          </label>
          <label>
            课程代码
            <input v-model.trim="item.code" maxlength="80" />
          </label>
          <label>
            学分
            <input v-model.number="item.credits" type="number" min="0" max="100" step=".01" required />
          </label>
          <label>
            {{ revision ? '开课学期' : '原文开课学期' }}
            <input v-model.trim="item.semester" :aria-label="revision ? '开课学期' : '原文开课学期'" aria-describedby="semester-help"
              placeholder="1、7-8、1/2 或留空" />
            <small id="semester-help">
              {{ semester !== item.semester ? '将按「' + semester + '」提交' : '区间从小到大，例如 7-8。多个学期用 / 分隔。' }}
            </small>
          </label>
          <label>
            {{ revision ? '时间段' : '行课时间段' }}
            <select v-model="item.period">
              <option v-for="(label, key) in periods" :key="key" :value="key">{{ label }}</option>
            </select>
          </label>
          <label>
            学分归属学期
            <select v-model="item.creditSemester">
              <option :value="null">按原文，区间待分配</option>
              <option v-for="i in 8" :key="i" :value="i">第{{ i }}学期</option>
            </select>
          </label>
          <label>
            修读分组
            <input v-model.trim="item.selectionGroup" list="groups" pattern="[A-Z_0-9]{1,80}" required />
          </label>
          <datalist id="groups"><option v-for="g in groups" :key="g" :value="g" /></datalist>
          <label>
            模块
            <input v-model.trim="item.module" maxlength="200" />
          </label>
          <label class="inline span-all">
            <input v-model="item.included" type="checkbox" />
            计入学分
          </label>
        </template>
        <template v-else>
          <template
            v-for="[side, title] in [
              ['from', '先修'],
              ['to', '后续'],
            ]"
            :key="side"
          >
            <label>
              {{ revision ? title + '课程原文' : side === 'from' ? '先修项原文' : '后续课程原文' }}
              <input v-model.trim="item[side + 'Name']" required maxlength="200" :autofocus="side === 'from'" />
            </label>
            <CoursePicker :model-value="item[side + 'Id'] || ''" @update:model-value="bind(side, $event)"
              :label="(revision ? '' : '绑定') + title + '课程'" :search-label="'筛选' + title + '项'" :courses="courses" prompt="暂未绑定" with-id>
              <option v-if="item[side + 'Id'] && !names.has(item[side + 'Id'])" :value="item[side + 'Id']">
                已移除（{{ item[side + 'Id'] }}）
              </option>
            </CoursePicker>
          </template>
          <label class="inline span-all">
            <input v-model="item.enabled" type="checkbox" />
            {{ revision ? '启用关系' : '启用此关系' }}
          </label>
        </template>
        <label>
          来源
          <input v-model="item.source" :required="!revision" maxlength="300" />
        </label>
        <label>
          PDF页序
          <input v-model.number="item.sourcePage" type="number" min="0" required />
        </label>
        <label class="span-all">
          备注
          <textarea v-model="item.note" rows="2" maxlength="2000" />
        </label>
      </div>
      <p v-if="error" class="notice error" role="alert">{{ error }}</p>
      <div class="modal-actions">
        <button class="secondary" type="button" :disabled="busy" @click="close">取消</button>
        <button class="primary" :disabled="busy">
          {{ revision ? (course ? '保存课程并校验' : '保存关系并校验') : '保存并重新分析' }}
        </button>
      </div>
    </form>
  </AppDialog>
</template>
