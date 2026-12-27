<script setup>
import { computed } from 'vue'
import { matchesCourse, searchKey } from '../domain'

const props = defineProps({
  label: String,
  title: String,
  searchLabel: { type: String, default: '按名称或代码筛选课程' },
  courses: Array,
  prompt: { type: String, default: '选择课程' },
  disabled: Boolean,
  required: Boolean,
  multiple: Boolean,
  withId: Boolean,
  autofocus: Boolean,
})
const selection = defineModel()
const search = defineModel('search', { default: '' })
const query = computed(() => searchKey(search.value))
const matches = computed(() => props.courses.filter((c) => matchesCourse(c, query.value)))
// Filtering a form must not silently unbind an existing course (including a multi-selection).
const retained = computed(() => {
  const selected = props.multiple ? selection.value : [selection.value]
  return props.courses.filter((c) => selected.includes(c.id) && !matchesCourse(c, query.value))
})
function selectOnlyMatch(event) {
  if (!event.isComposing && !props.multiple && matches.value.length === 1) selection.value = matches.value[0].id
}
</script>
<template>
  <div class="course-picker">
    <label v-if="courses.length > 8 || search" class="picker-search">
      <span>筛选课程 <small v-if="query" aria-live="polite">{{ matches.length }} 门</small></span>
      <input v-model="search" type="search" placeholder="名称或代码" :aria-label="searchLabel"
        :disabled="disabled" @keydown.enter.prevent="selectOnlyMatch" />
    </label>
    <label class="picker-options">
      <span>{{ title || label }}</span>
      <select v-model="selection" :aria-label="label" :required="required" :disabled="disabled"
        :multiple="multiple" :size="multiple ? 8 : undefined" :autofocus="autofocus">
        <option v-if="!multiple" value="">{{ prompt }}</option>
        <slot />
        <option v-for="c in retained" :key="c.id" :value="c.id">已选 · {{ c.name }}（不在筛选范围）</option>
        <option v-for="c in matches" :key="c.id" :value="c.id">{{ c.name }}{{ withId ? ' · ' + c.id : '' }}</option>
      </select>
    </label>
  </div>
</template>
<style scoped>
.course-picker { display:flex; flex-wrap:wrap; align-items:end; gap:10px; flex:1 1 355px }
.picker-search { flex:1 1 145px }
.picker-options { flex:2 1 190px }
small { display:inline }
select,input { width:100% }
</style>
