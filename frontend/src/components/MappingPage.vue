<script setup>
import { computed, ref } from 'vue'
import { api } from '../api'
import { s, courses, course, action, refresh, notify, activePlans, inPair } from '../store'
import { correspondenceTypes } from '../domain'
const search = ref(''),
  kind = ref('ALL'),
  status = ref('ACTIVE'),
  editing = ref(null),
  history = ref(null)
const all = computed(() => s.workspace.correspondences.filter(inPair))
const mappings = computed(() => s.workspace.mappings.filter(inPair))
const priority = ['MERGE', 'SPLIT', 'RESTRUCTURED', 'RENAME', 'ADDED', 'REMOVED', 'EQUIVALENT']
const shown = computed(() => {
  const query = search.value.trim().toLowerCase()
  const match = (id) => course(id)?.name.toLowerCase().includes(query)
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
      <input v-model="search" placeholder="搜索课程名称" aria-label="对应组搜索" />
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
            <th>操作</th>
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
            <td>
              <div class="vertical-actions">
                <button class="link" @click="edit(g)">编辑</button>
                <button class="link" @click="showHistory(g)">查看历史</button>
                <button
                  v-if="g.status !== 'REJECTED'"
                  class="link danger"
                  :disabled="s.busy"
                  @click="save({ ...g, status: 'REJECTED' }, '对应已停用，历史保留')"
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
  <div v-if="editing" class="modal-layer" @click.self="editing = null">
    <section class="modal panel" role="dialog" aria-modal="true" aria-label="编辑课程对应组">
      <div class="section-heading">
        <h2>编辑课程对应</h2>
        <button class="ghost" @click="editing = null">关闭</button>
      </div>
      <form @submit.prevent="save(editing)">
        <div class="form-grid modal-fields">
          <label>
            对应类型
            <select v-model="editing.type" aria-label="编辑对应类型">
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
          <label>
            {{ activePlans[0]?.versionLabel }}版课程（可多选）
            <select v-model="editing.oldCourseIds" multiple size="8" aria-label="旧版对应组课程">
              <option v-for="c in available(s.request.oldPlanId, 'oldCourseIds')" :key="c.id" :value="c.id">
                {{ c.name }}
              </option>
            </select>
          </label>
          <label>
            {{ activePlans[1]?.versionLabel }}版课程（可多选）
            <select v-model="editing.newCourseIds" multiple size="8" aria-label="新版对应组课程">
              <option v-for="c in available(s.request.newPlanId, 'newCourseIds')" :key="c.id" :value="c.id">
                {{ c.name }}
              </option>
            </select>
          </label>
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
        <p v-if="s.error" class="notice error">{{ s.error }}</p>
        <div class="modal-actions">
          <button class="secondary" type="button" @click="editing = null">取消</button>
          <button class="primary" :disabled="s.busy">保存并保留历史</button>
        </div>
      </form>
    </section>
  </div>
  <div v-if="history" class="modal-layer" @click.self="history = null">
    <section class="modal panel" role="dialog" aria-modal="true" aria-label="课程对应历史">
      <div class="section-heading">
        <h2>课程对应历史</h2>
        <button class="ghost" @click="history = null">关闭</button>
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
    </section>
  </div>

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
            <th></th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="m in mappings" :key="m.id">
            <td>{{ course(m.oldCourseId)?.name || '—' }}</td>
            <td>{{ course(m.newCourseId)?.name || '—' }}</td>
            <td>{{ m.note }}</td>
            <td>
              <button
                class="link"
                @click="
                  action(async () => {
                    await api(`/mappings/${m.id}`, undefined, 'DELETE')
                    await refresh()
                  })
                "
              >
                撤销单门对应
              </button>
            </td>
          </tr>
        </tbody>
      </table>
    </div>
  </section>
</template>
