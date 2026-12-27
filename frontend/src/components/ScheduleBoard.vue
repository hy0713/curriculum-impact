<script setup>
import { computed, ref } from 'vue'
import { fixedSemester, periods, matchesCourse, searchKey } from '../domain'
const props = defineProps({
  courses: Array,
  moves: Array,
  selectedIds: Array,
  selectedCourse: String,
  busy: Boolean,
  preflight: Object,
  preflightBusy: Boolean,
  showAll: Boolean,
  readOnly: Boolean,
})
const emit = defineEmits(['move', 'select'])
const dragged = ref(null),
  over = ref('')
const search = defineModel('search', { default: '' })
const onlySelected = ref(!props.showAll)
const scroller = ref(null)
function locateSemester(event) {
  const column = scroller.value.querySelectorAll('.semester-column')[Number(event.target.value) - 1]
  scroller.value.scrollTo({ left: column.offsetLeft, top: 0 })
  scroller.value.scrollIntoView({ block: 'start' })
  column.querySelector('header').focus({ preventScroll: true })
  event.target.value = ''
}
const lanes = Object.entries(periods).map(([id, name]) => ({ id, name }))
const placementLabels = { GREEN: '已检查无冲突', YELLOW: '需核实', RED: '先修冲突', GRAY: '缺少可检查关系' }
const moved = computed(() => new Set(props.moves.map((m) => m.courseId)))
const board = computed(() => {
  const selected = new Set(props.selectedIds)
  const query = searchKey(search.value)
  const groups = new Map()
  for (const course of props.courses) {
    if (!matchesCourse(course, query)) continue
    if (onlySelected.value && course.selectionGroup !== 'REQUIRED' && !selected.has(course.id)) continue
    const sem = fixedSemester(course)
    const key = sem ? sem + course.period : 'pending'
    if (!groups.has(key)) groups.set(key, [])
    groups.get(key).push(course)
  }
  return groups
})
const cards = (semester, lane) => board.value.get(semester + lane) || []
const unplaced = computed(() => board.value.get('pending') || [])
function start(event, c) {
  dragged.value = c.id
  emit('select', c.id)
  event.dataTransfer.effectAllowed = 'move'
  event.dataTransfer.setData('text/plain', c.id)
}
function placement(semester, lane) {
  return props.preflightBusy
    ? null
    : props.preflight?.placements.find(
        (p) => p.semester === String(semester) && p.period === lane,
      )
}
function drop(event, semester, lane) {
  const id = event.dataTransfer.getData('text/plain') || dragged.value
  if (!props.readOnly && !props.busy && props.courses.some((c) => c.id === id))
    emit('move', id, semester, lane)
  dragged.value = null
  over.value = ''
}
</script>
<template>
  <div class="toolbar">
    <input v-model="search" type="search" placeholder="筛选课表和选课列表" aria-label="试调表课程搜索" />
    <label class="inline">
      <input v-model="onlySelected" type="checkbox" />
      仅显示必修及已选课程
    </label>
    <select class="push" aria-label="定位学期" @change="locateSemester">
      <option disabled selected value="">定位到学期</option>
      <option v-for="i in 8" :key="i" :value="i">第 {{ i }} 学期</option>
    </select>
  </div>
  <p v-if="search && !board.size" class="notice small">
    当前课表筛选范围内没有课程。{{ onlySelected ? '可取消「仅显示必修及已选课程」后再查找。' : '请检查名称、课程代码或编号。' }}
  </p>
  <div v-if="unplaced.length" class="unplaced">
    <strong>区间 / 待安排课程</strong>
    <span v-if="!readOnly" class="muted">可拖入具体学期。</span>
    <div class="unplaced-cards">
      <button
        v-for="c in unplaced"
        :key="c.id"
        class="course-card"
        :aria-pressed="selectedCourse === c.id"
        :draggable="!busy && !readOnly"
        @dragstart="start($event, c)"
        @dragend="dragged = null"
        @click="emit('select', c.id)"
      >
        {{ c.name }}
        <small>{{ c.credits }} 学分 · 第{{ c.semester || '?' }}学期</small>
      </button>
    </div>
  </div>
  <div ref="scroller" class="schedule-scroll" tabindex="0" role="region" aria-label="八学期课程表，可横向滚动">
    <div class="schedule-grid">
      <div v-for="semester in 8" :key="semester" class="semester-column">
        <header tabindex="-1">
          <span>SEMESTER {{ semester.toString().padStart(2, '0') }}</span>
          <strong>第 {{ semester }} 学期</strong>
        </header>
        <div
          v-for="lane in lanes"
          :key="lane.id"
          class="schedule-lane"
          :data-period="lane.id"
          :class="[placement(semester, lane.id)?.state, { 'drag-over': over === `${semester}-${lane.id}` }]"
          :title="placement(semester, lane.id)?.reasons.join('\n')"
          @dragover.prevent="over = `${semester}-${lane.id}`"
          @dragleave.self="over = ''"
          @drop.prevent="drop($event, semester, lane.id)"
        >
          <span class="lane-label">
            {{ lane.name }}
            <b v-if="placement(semester, lane.id)?.reminders.length" class="lane-reminder">
              提醒 {{ placement(semester, lane.id).reminders.length }}
            </b>
          </span>
          <span class="placement-label">
            {{ placementLabels[placement(semester, lane.id)?.state] }}
          </span>
          <button
            v-for="c in cards(semester, lane.id)"
            :key="c.id"
            class="course-card"
            :aria-pressed="selectedCourse === c.id"
            :class="{ moved: moved.has(c.id), dragging: dragged === c.id }"
            :draggable="!busy && !readOnly"
            @dragstart="start($event, c)"
            @dragend="dragged = null; over = ''"
            @click="emit('select', c.id)"
          >
            <span>{{ c.name }}</span>
            <small>
              {{ c.credits }} 学分
              <b v-if="moved.has(c.id)">已调整</b>
            </small>
          </button>
          <span v-if="!readOnly && !cards(semester, lane.id).length" class="drop-hint">拖入课程</span>
        </div>
      </div>
    </div>
  </div>
  <p v-if="!readOnly" class="muted small">也可选择课程后通过表单调整开课时间。</p>
</template>
