<script setup>
import { computed, ref } from 'vue'
import { api } from '../api'
import { s, courses, course, action, refresh, notify, activePlans, inPair } from '../store'
import { correspondenceTypes, searchKey, matchesCourse } from '../domain'
import AppDialog from './AppDialog.vue'
import CoursePicker from './CoursePicker.vue'
const search = ref(''),
  kind = ref('ALL'),
  status = ref('ACTIVE'),
  editing = ref(null),
  history = ref(null)
const all = computed(() => s.workspace.correspondences.filter(inPair))
const mappings = computed(() => s.workspace.mappings.filter(inPair))
const priority = ['MERGE', 'SPLIT', 'RESTRUCTURED', 'RENAME', 'ADDED', 'REMOVED', 'EQUIVALENT']
const shown = computed(() => {
  const query = searchKey(search.value)
  const match = (id) => course(id) && matchesCourse(course(id), query)
  return all.value
    .filter((g) => {
      if (kind.value !== 'ALL' && g.type !== kind.value) return false
      if (status.value !== 'ALL' && (status.value === 'ACTIVE') === (g.status === 'REJECTED')) return false
      return !query || g.oldCourseIds.some(match) || g.newCourseIds.some(match)
    })
    .sort((a, b) => priority.indexOf(a.type) - priority.indexOf(b.type))
})
async function save(g, message = '对应记录已保存') {
  const submittedForm = editing.value
  return action(async () => {
    await api('/correspondences', g)
    if (editing.value === submittedForm) editing.value = null
    await refresh()
  }, message)
}
function disableGroup(g) {
  const names = [...g.oldCourseIds, ...g.newCourseIds].map((id) => course(id)?.name || id)
  if (window.confirm(`确定停用「${[...new Set(names)].join('、')}」的课程对应吗？历史记录会保留。`))
    save({ ...g, status: 'REJECTED' }, '对应已停用，历史保留')
}
function removeMapping(m) {
  if (!window.confirm('确定撤销这条单门课程对应吗？将重新计算版本差异。')) return
  action(async () => {
    await api(`/mappings/${m.id}`, undefined, 'DELETE')
    await refresh()
  })
}
function edit(g) {
  editing.value = g
    ? { ...g, oldCourseIds: [...g.oldCourseIds], newCourseIds: [...g.newCourseIds] }
    : {
        id: `G${crypto.randomUUID().replaceAll('-', '')}`,
        oldPlanId: s.request.oldPlanId,
        newPlanId: s.request.newPlanId,
        type: 'EQUIVALENT',
        oldCourseIds: [],
        newCourseIds: [],
        status: 'REVIEWED',
        confidence: 'MEDIUM',
        evidence: '',
        note: '',
      }
}
function available(plan, field) {
  const used = new Set(mappings.value.flatMap((m) => [m.oldCourseId, m.newCourseId]))
  for (const g of all.value)
    if (g.id !== editing.value.id && g.status !== 'REJECTED') for (const id of g[field]) used.add(id)
  return courses(plan).filter((c) => !used.has(c.id))
}
async function showHistory(g) {
  await action(async () => {
    history.value = { group: g, entries: (await api(`/correspondences/${g.id}/history`)).reverse() }
  })
}
function eventPayload(entry) {
  try {
    return JSON.parse(entry.next_payload)
  } catch {
    return { note: '' }
  }
}
function historyNote(entry) {
  const p = eventPayload(entry)
  if (p.note?.startsWith('系统基于已提供材料')) return ''
  if (p.note?.startsWith('资料校核批次')) return '已对照两版原始课程表及附表复核。'
  return p.note || ''
}
async function supplement() {
  await action(async () => {
    const result = await api('/correspondences/infer', {
      oldPlanId: s.request.oldPlanId,
      newPlanId: s.request.newPlanId,
    })
    await refresh()
    notify(`补充 ${result.inferred} 组对应，已有和已停用记录保持不变`)
  })
}
</script>
<template>
  <div class="page-title">
    <div>
      <span class="eyebrow">CURRICULUM CORRESPONDENCE</span>
      <h1>跨版课程对应</h1>
      <p>两版课程的名称、整合、拆分和重组关系已整理，可直接查看变化依据与修订记录。</p>
    </div>
    <button class="secondary" :disabled="s.busy" @click="supplement">补充新增数据的对应</button>
  </div>
  <section class="panel">
    <div class="section-heading">
      <h2>
        课程对应
        <span class="muted">{{ all.filter((g) => g.status !== 'REJECTED').length }} 组</span>
      </h2>
      <button class="secondary" @click="edit()">新增对应组</button>
    </div>
    <div class="toolbar">
      <input v-model="search" type="search" placeholder="名称、代码或编号" aria-label="对应组搜索" />
      <select v-model="kind" aria-label="对应类型">
        <option value="ALL">全部类型</option>
        <option v-for="(label, key) in correspondenceTypes" :key="key" :value="key">{{ label }}</option>
      </select>
      <select v-model="status" aria-label="对应状态">
        <option value="ACTIVE">有效对应</option>
        <option value="REJECTED">已停用</option>
        <option value="ALL">全部记录</option>
      </select>
    </div>
    <div class="table-wrap">
      <table class="correspondence-table">
        <thead>
          <tr>
            <th>关系类型</th>
            <th v-for="plan in activePlans" :key="plan.id">{{ plan.versionLabel }}版课程</th>
            <th>对应依据</th>
            <th class="row-actions">操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="g in shown" :key="g.id">
            <td>
              <span class="badge CHANGED">{{ correspondenceTypes[g.type] }}</span>
              <small v-if="g.status === 'REJECTED'">已停用</small>
            </td>
            <td v-for="(ids, i) in [g.oldCourseIds, g.newCourseIds]" :key="i">
              <article v-for="id in ids" :key="id" class="group-course">
                <strong>{{ course(id)?.name }}</strong>
                <small>
                  {{ course(id)?.credits }}学分
                  <span v-if="course(id)?.sourcePage">· PDF第{{ course(id).sourcePage }}页</span>
                </small>
              </article>
              <span v-if="!ids.length">—</span>
            </td>
            <td>
              <details>
                <summary class="evidence-summary">
                  {{ g.evidence.slice(0, 100) }}{{ g.evidence.length > 100 ? '…' : '' }}
                </summary>
                <p class="small muted">{{ g.evidence }}</p>
              </details>
            </td>
            <td class="row-actions">
              <div class="vertical-actions">
                <button class="link" @click="edit(g)">编辑</button>
                <button class="link" @click="showHistory(g)">查看历史</button>
                <button
                  v-if="g.status !== 'REJECTED'"
                  class="link danger"
                  :disabled="s.busy"
                  @click="disableGroup(g)"
                >
                  停用
                </button>
              </div>
            </td>
          </tr>
        </tbody>
      </table>
      <p v-if="!shown.length" class="empty">当前筛选没有对应记录。</p>
    </div>
  </section>
  <AppDialog v-if="editing" v-slot="{ close }" label="编辑课程对应组" :draft="editing" :busy="s.busy" @close="editing = null">
    <div class="section-heading">
      <h2>编辑课程对应</h2>
      <button class="ghost" :disabled="s.busy" @click="close">关闭</button>
    </div>
    <form @submit.prevent="save(editing)">
      <div class="form-grid modal-fields" :inert="s.busy">
        <label>
          对应类型
          <select v-model="editing.type" aria-label="编辑对应类型" autofocus>
            <option v-for="(label, key) in correspondenceTypes" :key="key" :value="key">{{ label }}</option>
          </select>
        </label>
        <label class="inline">
          <input
            type="checkbox"
            :checked="editing.status !== 'REJECTED'"
            @change="editing.status = $event.target.checked ? 'REVIEWED' : 'REJECTED'"
          />
          启用此对应
        </label>
        <CoursePicker v-model="editing.oldCourseIds" multiple label="旧版对应组课程" search-label="筛选旧版课程"
          :title="activePlans[0]?.versionLabel + '版课程（可多选）'"
          :courses="available(s.request.oldPlanId, 'oldCourseIds')" />
        <CoursePicker v-model="editing.newCourseIds" multiple label="新版对应组课程" search-label="筛选新版课程"
          :title="activePlans[1]?.versionLabel + '版课程（可多选）'"
          :courses="available(s.request.newPlanId, 'newCourseIds')" />
        <label class="span-all">
          对应依据
          <textarea v-model="editing.evidence" rows="5" required maxlength="12000" aria-label="对应依据"></textarea>
        </label>
        <label class="span-all">
          修订备注
          <textarea v-model="editing.note" rows="2" maxlength="3000" aria-label="修订备注"></textarea>
        </label>
      </div>
      <p class="small muted">
        整合：旧多对新一；拆分：旧一对新多；重组可按课程或模块对照。调整成员前，先停用其他占用这些课程的对应组。Ctrl或Shift可多选。
      </p>
      <p v-if="s.error" class="notice error" role="alert">{{ s.error }}</p>
      <div class="modal-actions">
        <button class="secondary" type="button" :disabled="s.busy" @click="close">取消</button>
        <button class="primary" :disabled="s.busy">保存并保留历史</button>
      </div>
    </form>
  </AppDialog>
  <AppDialog v-if="history" v-slot="{ close }" label="课程对应历史" @close="history = null">
    <div class="section-heading">
      <h2>课程对应历史</h2>
      <button class="ghost" @click="close">关闭</button>
    </div>
    <article v-for="(event, i) in history.entries" :key="i" class="audit-event">
      <strong>
        {{
          {
            INFER: '首次整理',
            INFERRED: '更新对应',
            REVIEWED: '资料校核',
            CONFIRMED: '保存对应',
            REJECTED: '停用对应',
          }[event.action] || '修订记录'
        }}
      </strong>
      <small>
        {{ event.changed_at.replace('T', ' ').slice(0, 19) }}
        <span v-if="i > 0">· 历史版本</span>
      </small>
      <p class="small">{{ eventPayload(event).evidence }}</p>
      <p v-if="historyNote(event)" class="small muted">{{ historyNote(event) }}</p>
    </article>
  </AppDialog>

  <section v-if="mappings.length" class="panel">
    <h2>已有单门对应</h2>
    <p class="small muted">这些单门对应优先于重叠的对应组；可撤销后改用分组对应。</p>
    <div class="table-wrap">
      <table>
        <thead>
          <tr>
            <th>旧版</th>
            <th>新版</th>
            <th>说明</th>
            <th class="row-actions">操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="m in mappings" :key="m.id">
            <td>{{ course(m.oldCourseId)?.name || '—' }}</td>
            <td>{{ course(m.newCourseId)?.name || '—' }}</td>
            <td>{{ m.note }}</td>
            <td class="row-actions">
              <button class="link danger" :disabled="s.busy" @click="removeMapping(m)">撤销单门对应</button>
            </td>
          </tr>
        </tbody>
      </table>
    </div>
  </section>
</template>
