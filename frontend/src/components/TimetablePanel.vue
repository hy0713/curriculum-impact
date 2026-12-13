<script setup>
import { computed, ref } from 'vue'
import { s, courses, course, selected, notify } from '../store'
import { periods } from '../domain'
const open = ref(false),
  editing = ref(null),
  precise = ref(false)
const entries = computed(() => s.timetables[s.boardPlanId] || [])
const warnings = computed(() => s.preview?.timeWarnings || [])
const exactOnly = ref(false),
  search = ref('')
const shown = computed(() =>
  warnings.value.filter((w) => (!exactOnly.value || w.kind === 'EXACT_OVERLAP') && w.message.includes(search.value)),
)
const find = course
function add(entry) {
  editing.value = entry
    ? { ...entry }
    : {
        id: `T${crypto.randomUUID().replaceAll('-', '')}`,
        courseId: '',
        kind: 'REGULAR',
        semester: 3,
        period: 'UNKNOWN',
        weekFrom: 1,
        weekTo: 16,
        weekPattern: 'ALL',
        dayOfWeek: 1,
        sectionFrom: 1,
        sectionTo: 2,
        note: '',
      }
  precise.value = entry ? entry.weekFrom != null : false
  open.value = true
}
function save() {
  const t = { ...editing.value }
  if (!t.courseId) return
  if (!precise.value) for (const k of ['weekFrom', 'weekTo', 'dayOfWeek', 'sectionFrom', 'sectionTo']) t[k] = null
  else for (const k of ['weekFrom', 'weekTo', 'dayOfWeek', 'sectionFrom', 'sectionTo']) t[k] = Number(t[k])
  if (t.kind === 'REGULAR') t.semester = null
  else t.semester = Number(t.semester)
  const c = find(t.courseId)
  if (t.kind === 'REGULAR' && c.selectionGroup !== 'REQUIRED' && !selected(s.boardPlanId).includes(c.id)) {
    if (s.boardPlanId === s.request.oldPlanId) s.request.oldSelectedIds.push(c.id)
    else s.request.newSelectedIds.push(c.id)
  }
  s.timetables[s.boardPlanId] = [...entries.value.filter((x) => x.id !== t.id), t]
  open.value = false
  notify('时间记录已保存到当前浏览器，保存试调时一并写入数据库；仅作提醒')
}
</script>
<template>
  <section class="panel timetable-panel">
    <div class="section-heading">
      <div>
        <h2>
          选修 / 重修时间提醒
          <span class="badge PENDING">非强制</span>
        </h2>
        <p class="small muted">精确课表未知时只提示可能重叠；提醒不阻止拖动、采用建议或保存。</p>
      </div>
      <button class="secondary" @click="add()">录入上课时间 / 添加重修</button>
    </div>
    <div class="toolbar">
      <input v-model="search" placeholder="筛选提醒课程" aria-label="时间提醒搜索" />
      <label class="inline">
        <input v-model="exactOnly" type="checkbox" />
        仅显示已录入时间的精确重叠
      </label>
      <span class="small muted">
        精确 {{ warnings.filter((x) => x.kind === 'EXACT_OVERLAP').length }} 条 · 可能
        {{ warnings.filter((x) => x.kind === 'POSSIBLE_OVERLAP').length }} 条
      </span>
    </div>
    <details v-if="entries.length" class="time-records">
      <summary>查看已录入 {{ entries.length }} 条时间记录（随试调保存）</summary>
      <div class="table-wrap">
        <table>
          <thead>
            <tr>
              <th>课程</th>
              <th>类型 / 时间</th>
              <th>操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="t in entries" :key="t.id">
              <td>{{ find(t.courseId)?.name }}</td>
              <td>
                {{ t.kind === 'RETAKE' ? `第${t.semester}学期重修` : '正常修读，学期随课程试调' }}
                <small>
                  {{
                    t.weekFrom
                      ? `第${t.weekFrom}—${t.weekTo}周 / 星期${t.dayOfWeek} / 第${t.sectionFrom}—${t.sectionTo}节 / ${{ ALL: '每周', ODD: '单周', EVEN: '双周' }[t.weekPattern]}`
                      : '仅记录时间段，尚无精确时间'
                  }}
                </small>
              </td>
              <td>
                <button class="link" @click="add(t)">编辑</button>
                <button
                  class="ghost danger"
                  @click="s.timetables[s.boardPlanId] = entries.filter((x) => x.id !== t.id)"
                >
                  删除
                </button>
              </td>
            </tr>
          </tbody>
        </table>
      </div>
    </details>
    <p v-if="!shown.length" class="empty">当前范围没有该类时间提醒。未录入精确课表时不能据此断言不存在撞课。</p>
    <div v-else class="reminder-list">
      <article v-for="w in shown" :key="w.id" class="finding">
        <span class="badge" :class="w.kind === 'EXACT_OVERLAP' ? 'time-exact' : 'PENDING'">
          {{ w.kind === 'EXACT_OVERLAP' ? '录入时间重叠' : '可能重叠' }} · 仅提醒
        </span>
        <p>{{ w.message }}</p>
        <small>{{ w.evidence }}</small>
      </article>
    </div>
  </section>
  <div v-if="open" class="modal-layer" @click.self="open = false">
    <section class="modal panel" role="dialog" aria-modal="true" aria-label="录入上课时间">
      <div class="section-heading">
        <h2>录入上课时间 / 重修安排</h2>
        <button class="ghost" @click="open = false">关闭</button>
      </div>
      <form @submit.prevent="save">
        <div class="form-grid modal-fields">
          <label class="span-all">
            课程
            <select v-model="editing.courseId" required aria-label="时间记录课程">
              <option value="">选择本版课程</option>
              <option v-for="c in courses(s.boardPlanId)" :key="c.id" :value="c.id">{{ c.name }}</option>
            </select>
          </label>
          <label>
            修读类型
            <select v-model="editing.kind" aria-label="修读类型">
              <option value="REGULAR">正常修读（含选修）</option>
              <option value="RETAKE">重修：额外上课记录</option>
            </select>
          </label>
          <label v-if="editing.kind === 'RETAKE'">
            重修学期
            <select v-model="editing.semester" aria-label="重修学期">
              <option v-for="i in 8" :key="i" :value="i">第{{ i }}学期</option>
            </select>
          </label>
          <label v-if="editing.kind === 'RETAKE'">
            重修时间段
            <select v-model="editing.period">
              <option v-for="(name, key) in periods" :key="key" :value="key">{{ name }}</option>
            </select>
          </label>
          <label class="inline span-all">
            <input v-model="precise" type="checkbox" aria-label="填写精确周次星期节次" />
            已有课表，填写精确周次、星期和节次
          </label>
          <template v-if="precise">
            <label>
              起始周
              <input v-model="editing.weekFrom" type="number" min="1" max="30" required aria-label="起始周" />
            </label>
            <label>
              结束周
              <input
                v-model="editing.weekTo"
                type="number"
                :min="editing.weekFrom || 1"
                max="30"
                required
                aria-label="结束周"
              />
            </label>
            <label>
              单双周
              <select v-model="editing.weekPattern" aria-label="单双周">
                <option value="ALL">每周</option>
                <option value="ODD">单周</option>
                <option value="EVEN">双周</option>
              </select>
            </label>
            <label>
              星期
              <select v-model="editing.dayOfWeek" aria-label="星期">
                <option v-for="i in 7" :key="i" :value="i">星期{{ i }}</option>
              </select>
            </label>
            <label>
              开始节次
              <input v-model="editing.sectionFrom" type="number" min="1" max="16" required aria-label="开始节次" />
            </label>
            <label>
              结束节次
              <input
                v-model="editing.sectionTo"
                type="number"
                :min="editing.sectionFrom || 1"
                max="16"
                required
                aria-label="结束节次"
              />
            </label>
          </template>
          <label class="span-all">
            来源或说明
            <input
              v-model="editing.note"
              maxlength="1000"
              placeholder="例如：实际课表录入；不要将示例时间当作学院安排"
            />
          </label>
        </div>
        <p class="notice info small">
          正常修读的学期随试调课程移动。重修仅增加一条上课安排，不移动原课程、不重复增加学分。录入普通选修课时间时会将该课纳入当前修读选择。
        </p>
        <div class="modal-actions">
          <button class="secondary" type="button" @click="open = false">取消</button>
          <button class="primary" type="submit">保存时间记录</button>
        </div>
      </form>
    </section>
  </div>
</template>
