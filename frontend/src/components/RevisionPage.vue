<script setup>
import { computed, onMounted, ref } from 'vue'
import { api } from '../api'
import { s, coursePlans } from '../store'
import RecordEditor from './RecordEditor.vue'
import { periods, newRecord, searchKey, matchesCourse } from '../domain'
import ScheduleBoard from './ScheduleBoard.vue'
import CoursePicker from './CoursePicker.vue'
import RevisionReview from './RevisionReview.vue'

const entries = ref([])
const detail = ref(null)
const busy = ref(false)
const error = ref('')
const name = ref('')
const baselines = computed(() =>
  s.workspace.plans.filter((plan) => s.workspace.courses.some((course) => course.planId === plan.id)),
)
const basis = ref(`plan:${coursePlans.value.at(-1)?.id || baselines.value[0]?.id || ''}`)
const selectedCourse = ref('')
const editing = ref(null),
  kind = ref('courses'),
  fresh = ref(false)
const courseSearch = ref('')
const pickerSearch = ref('')
const edgeSearch = ref('')
const acknowledged = ref(false)
const draft = computed(() => detail.value?.draft)
const locked = computed(() => Boolean(detail.value?.entry.finalizedAt))
const finalized = computed(() => entries.value.filter((entry) => entry.finalizedAt))
const mutable = computed(() => Boolean(draft.value) && !locked.value && !busy.value)
const courseList = computed(() => {
  const query = searchKey(courseSearch.value)
  return (draft.value?.courses || []).filter((c) =>
    matchesCourse(c, query) || searchKey(c.selectionGroup).includes(query))
})
const relations = computed(() => {
  const query = searchKey(edgeSearch.value)
  return (draft.value?.prerequisites || []).filter((e) =>
    searchKey(`${e.fromName} ${e.toName} ${courseName(e.fromId)} ${courseName(e.toId)}`).includes(query) ||
      [e.fromId, e.toId].some(id => courseMap.value.has(id) && matchesCourse(courseMap.value.get(id), query)))
})
const courseMap = computed(() => new Map((draft.value?.courses || []).map((c) => [c.id, c])))
const moved = computed(() => {
  const original = new Map(detail.value.baseline.data.courses.map((c) => [c.id, c]))
  return draft.value.courses
    .filter((c) => {
      const previous = original.get(c.id)
      return previous && (previous.semester !== c.semester || previous.period !== c.period)
    })
    .map((c) => ({ courseId: c.id }))
})

async function perform(task) {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try {
    await task()
  } catch (failure) {
    error.value = failure.message
  } finally {
    busy.value = false
  }
}
function apply(result) {
  if (result.entry.id !== detail.value?.entry.id) pickerSearch.value = ''
  detail.value = result
  const index = entries.value.findIndex((entry) => entry.id === result.entry.id)
  if (index < 0) entries.value.unshift(result.entry)
  else entries.value[index] = result.entry
  acknowledged.value = false
  if (!courseMap.value.has(selectedCourse.value)) selectedCourse.value = ''
}
async function load(id) {
  await perform(async () => {
    apply(await api(`/revisions/${id}`))
    editing.value = null
  })
}
async function create() {
  await perform(async () => {
    const [kind, id] = basis.value.split(':')
    apply(
      await api('/revisions', {
        name: name.value.trim(),
        [kind === 'plan' ? 'planId' : 'parentId']: id,
      }),
    )
    name.value = ''
    courseSearch.value = edgeSearch.value = ''
  })
}
async function save(changes) {
  if (!mutable.value) return
  await perform(async () => {
    const { id, editVersion } = detail.value.entry
    apply(await api(`/revisions/${id}`, { editVersion, draft: { ...draft.value, ...changes } }, 'PUT'))
    editing.value = null
  })
}
async function finalize() {
  if (!window.confirm('确认定版？定版后可查看、导出或作为下一轮修订的基线。')) return
  await perform(async () => {
    const { id, editVersion } = detail.value.entry
    apply(await api(`/revisions/${id}/finalize`, { editVersion, acknowledged: acknowledged.value }))
  })
}
function edit(type, record) {
  kind.value = type
  fresh.value = !record
  editing.value = record ? { ...record } : newRecord(detail.value.baseline.plan.id, type, '修订草稿')
}
function saveRecord(item) {
  const list = draft.value[kind.value]
  const updated = fresh.value ? [...list, item] : list.map((x) => (x.id === item.id ? item : x))
  return save({ [kind.value]: updated })
}
function move(id, semester, period) {
  const previous = courseMap.value.get(id)
  if (!previous || (previous.semester === String(semester) && previous.period === period)) return
  return save({
    courses: draft.value.courses.map((c) =>
      c.id === id
        ? {
            ...c,
            semester: String(semester),
            period,
            creditSemester: c.semester === String(semester) ? c.creditSemester : null,
          }
        : c,
    ),
  })
}
function removeCourse(course) {
  if (!window.confirm(`从草稿删除「${course.name}」？相关先修关系会保留供检查和处理。`)) return
  return save({
    courses: draft.value.courses.filter((c) => c.id !== course.id),
    selectedIds: draft.value.selectedIds.filter((id) => id !== course.id),
  })
}
function setSelected(id, selected) {
  const ids = draft.value.selectedIds.filter((value) => value !== id)
  if (selected) ids.push(id)
  return save({ selectedIds: ids })
}
function courseName(id) {
  if (!id) return '待绑定'
  return courseMap.value.get(id)?.name || `已移除（${id}）`
}
function removeEdge(edge) {
  if (!window.confirm(`从草稿删除先修关系「${edge.fromName} → ${edge.toName}」？`)) return
  return save({ prerequisites: draft.value.prerequisites.filter((e) => e.id !== edge.id) })
}
onMounted(() =>
  perform(async () => {
    entries.value = await api('/revisions')
    if (s.openRevisionId) {
      const id = s.openRevisionId
      s.openRevisionId = ''
      apply(await api(`/revisions/${id}`))
    }
  }),
)
</script>

<template>
  <div class="page-title">
    <div>
      <h1>培养方案修订</h1>
      <p>从原版或已定版方案建立草稿，也可从课程试调表转入。复核后定版并导出前后差异。</p>
    </div>
  </div>
  <p v-if="error && !editing" class="notice error" role="alert">{{ error }}</p>
  <section class="panel">
    <form class="form-grid" @submit.prevent="create">
      <label>
        修订基线
        <select v-model="basis" :disabled="busy">
          <optgroup label="原始方案">
            <option v-for="plan in baselines" :key="plan.id" :value="`plan:${plan.id}`">{{ plan.name }}</option>
          </optgroup>
          <optgroup v-if="finalized.length" label="已定版方案">
            <option v-for="entry in finalized" :key="entry.id" :value="`revision:${entry.id}`">
              {{ entry.name }} · {{ new Date(entry.finalizedAt).toLocaleString() }}
            </option>
          </optgroup>
        </select>
      </label>
      <label class="grow">
        修订方案名称
        <input v-model="name" required maxlength="200" :disabled="busy" placeholder="例如：专业课程调整" />
      </label>
      <button type="submit" class="primary align-end" :disabled="busy || !name.trim()">创建修订草稿</button>
    </form>
    <div v-if="entries.length" class="scenario-list">
      <article v-for="entry in entries" :key="entry.id">
        <div>
          <strong>{{ entry.name }}</strong>
          <small>{{ new Date(entry.finalizedAt || entry.createdAt).toLocaleString() }}</small>
        </div>
        <span class="badge" :class="entry.finalizedAt ? 'UNCHANGED' : 'PENDING'">
          {{ entry.finalizedAt ? '已定版' : '草稿' }}
        </span>
        <button class="secondary" :aria-label="`打开 ${entry.name}`" :disabled="busy" @click="load(entry.id)">
          打开
        </button>
      </article>
    </div>
  </section>

  <template v-if="detail">
    <section class="panel">
      <div class="section-heading">
        <div>
          <h2>{{ detail.entry.name }}</h2>
          <p class="small muted">
            基线为 {{ detail.baseline.label }}，快照建立于 {{ new Date(detail.entry.createdAt).toLocaleString() }}
          </p>
          <p v-if="detail.baseline.trial" class="small muted">
            由课程试调创建 · 原方案数据标记 {{ detail.baseline.trial.planVersion }} · 个人上课时间、重修提醒仅保留在试调中
          </p>
        </div>
        <span class="badge" :class="locked ? 'UNCHANGED' : 'PENDING'">{{ locked ? '已定版' : '草稿' }}</span>
      </div>
      <div class="toolbar">
        <button class="secondary" :disabled="busy" @click="load(detail.entry.id)">重新载入</button>
        <a class="button secondary" :href="`/api/revisions/${detail.entry.id}/report`" download>导出修订对比报告</a>
        <label v-if="!locked" class="inline">
          <input
            type="checkbox"
            :checked="draft.allowSameSemesterHalves"
            :disabled="busy"
            @change="save({ allowSameSemesterHalves: $event.target.checked })"
          />
          允许同学期上半 → 下半
        </label>
        <span v-else class="small muted">
          {{ draft.allowSameSemesterHalves ? '允许同学期上半 → 下半' : '先修安排在更早学期' }}
        </span>
        <span class="small muted" role="status">
          {{ busy ? '正在保存或校验…' : locked ? '本版已锁定' : '草稿已保存' }}
        </span>
      </div>
    </section>

    <section class="panel board-panel revision-board">
      <div class="section-heading">
        <h2>开课顺序</h2>
        <button v-if="!locked" class="primary" :disabled="busy" @click="edit('courses')">新增课程</button>
      </div>
      <div v-if="!locked" class="toolbar">
        <CoursePicker v-model="selectedCourse" v-model:search="pickerSearch" :disabled="busy"
          label="调整课程" :courses="draft.courses" />
        <button
          class="secondary"
          :disabled="busy || !selectedCourse"
          @click="edit('courses', courseMap.get(selectedCourse))"
        >
          编辑课程与时间
        </button>
        <button
          class="ghost danger"
          :disabled="busy || !selectedCourse"
          @click="removeCourse(courseMap.get(selectedCourse))"
        >
          删除课程
        </button>
      </div>
      <ScheduleBoard
        :key="detail.entry.id"
        v-model:search="pickerSearch"
        :selected-course="selectedCourse"
        :courses="draft.courses"
        :moves="moved"
        :selected-ids="draft.selectedIds"
        :busy="busy"
        :read-only="locked"
        show-all
        @move="move"
        @select="selectedCourse = $event"
      />
    </section>

    <details class="panel">
      <summary>课程目录与学分统计范围（{{ draft.courses.length }} 门）</summary>
      <p class="small muted">
        必修直接统计。勾选方向和选修课程后按同一口径比较，区间课程可在编辑课程时填写学分归属学期。
      </p>
      <input v-model="courseSearch" type="search" placeholder="搜索名称、代码或分组" aria-label="修订课程搜索" />
      <div class="table-wrap revision-table">
        <table>
          <thead>
            <tr>
              <th>课程</th>
              <th>分组</th>
              <th>学分</th>
              <th>计入本次统计</th>
              <th v-if="!locked" class="row-actions">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="c in courseList" :key="c.id">
              <td>
                {{ c.name }}
                <small class="muted">{{ c.code }}</small>
              </td>
              <td>{{ c.selectionGroup }}</td>
              <td>{{ c.credits }}</td>
              <td>
                <span v-if="!c.included">排除</span>
                <span v-else-if="c.selectionGroup === 'REQUIRED'">必修</span>
                <label v-else class="inline">
                  <input
                    type="checkbox"
                    :aria-label="`统计 ${c.name}`"
                    :checked="draft.selectedIds.includes(c.id)"
                    :disabled="locked || busy"
                    @change="setSelected(c.id, $event.target.checked)"
                  />
                  计入
                </label>
              </td>
              <td v-if="!locked" class="row-actions"><button class="link" :disabled="busy" @click="edit('courses', c)">编辑</button></td>
            </tr>
          </tbody>
        </table>
      </div>
    </details>

    <details class="panel">
      <summary>先修关系（{{ draft.prerequisites.length }} 条）</summary>
      <div class="toolbar">
        <input v-model="edgeSearch" type="search" placeholder="搜索先修或后续课程" aria-label="修订先修关系搜索" />
        <button v-if="!locked" class="secondary" :disabled="busy" @click="edit('prerequisites')">新增先修关系</button>
      </div>
      <div class="table-wrap revision-table">
        <table>
          <thead>
            <tr>
              <th>先修课程</th>
              <th>后续课程</th>
              <th>状态</th>
              <th v-if="!locked" class="row-actions">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="edge in relations" :key="edge.id">
              <td>
                {{ edge.fromName }}
                <small class="muted">{{ courseName(edge.fromId) }}</small>
              </td>
              <td>
                {{ edge.toName }}
                <small class="muted">{{ courseName(edge.toId) }}</small>
              </td>
              <td>{{ edge.enabled ? '启用' : '停用' }}</td>
              <td v-if="!locked" class="row-actions">
                <button class="link" :disabled="busy" @click="edit('prerequisites', edge)">编辑</button>
                <button class="ghost danger" :disabled="busy" @click="removeEdge(edge)">删除</button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </details>

    <RevisionReview :review="detail.review" :parent-credits="detail.baseline.parentCredits" />
    <section v-if="!locked" class="panel">
      <div class="section-heading">
        <h2>定版</h2>
        <button
          class="primary"
          :disabled="
            busy ||
            !draft.courses.length ||
            !!detail.review.blockers.length ||
            (detail.review.warnings.length > 0 && !acknowledged)
          "
          @click="finalize"
        >
          确认定版
        </button>
      </div>
      <p v-if="detail.review.blockers.length" class="small text-danger">
        请先解决 {{ detail.review.blockers.length }} 项明确冲突或失效引用。
      </p>
      <label v-if="detail.review.warnings.length" class="inline">
        <input v-model="acknowledged" type="checkbox" :disabled="busy" />
        我已复核待核实项和学分提示
      </label>
    </section>
  </template>

  <RecordEditor
    v-if="editing"
    revision
    :item="editing"
    :fresh="fresh"
    :courses="draft.courses"
    :busy="busy"
    :error="error"
    @save="saveRecord"
    @close="editing = null"
  />
</template>

<style scoped>
.revision-table {
  max-height: 26rem;
  margin-top: 0.75rem;
}
.revision-board :deep(.schedule-scroll) {
  max-height: 34rem;
}
summary + .toolbar,
summary + p {
  margin-top: 0.8rem;
}
</style>
