<script setup>
import { ref, computed } from 'vue'
import { api } from '../api'
import { s, courses, course, action, refresh, notify, activePlans, resetReplacedPlan } from '../store'
import RecordEditor from './RecordEditor.vue'
import { periods, newRecord, matchesCourse, searchKey } from '../domain'
const tab = ref(s.showUnbound ? 'prerequisites' : 'courses'),
  search = ref(''),
  onlyUnresolved = ref(s.showUnbound),
  editing = ref(null),
  isNew = ref(false),
  file = ref(null),
  replace = ref(false),
  uploadKind = ref('courses')
s.showUnbound = false
const query = computed(() => searchKey(search.value))
const rows = computed(() => courses(s.planId).filter((c) => matchesCourse(c, query.value)))
const edges = computed(() =>
  s.workspace.prerequisites.filter(
    (e) =>
      e.planId === s.planId &&
      (!onlyUnresolved.value || (e.enabled && (!e.fromId || !e.toId))) &&
      (searchKey(`${e.fromName} ${e.toName}`).includes(query.value) ||
        [course(e.fromId), course(e.toId)].some(c => c && matchesCourse(c, query.value))),
  ),
)
function edit(record) {
  isNew.value = !record
  editing.value = record ? { ...record } : newRecord(s.planId, tab.value, '人工录入')
}
async function save(data) {
  const update = !isNew.value && tab.value === 'courses'
  await action(async () => {
    await api(update ? '/courses/' + data.id : '/' + tab.value, data, update ? 'PUT' : 'POST')
    editing.value = null
    await refresh()
  }, '数据已保存，分析结果已重新计算')
}
async function upload() {
  if (!file.value) return
  const planId = s.planId
  const replacing = replace.value && uploadKind.value === 'courses'
  if (
    replacing &&
    !window.confirm(
      `替换 ${planId} 版将清除该版课程、先修关系、相关课程对应、已存及未保存的试调，以及本页该版选课和时间设置。\n` +
      '导出的课程和先修 CSV 无法还原对应和试调。原有修订快照保留。确定替换？',
    )
  )
    return
  await action(async () => {
    const form = new FormData()
    form.append('file', file.value)
    const result = await api(
      `/plans/${planId}/import/${uploadKind.value}?replace=${replacing}`,
      form,
    )
    if (replacing) resetReplacedPlan(planId)
    replace.value = false
    await refresh()
    notify(`已导入 ${result.imported} 条记录`)
  })
}
</script>
<template>
  <div class="page-title">
    <div>
      <span class="eyebrow">SOURCE DATA & RULES</span>
      <h1>课程与先修数据</h1>
      <p>保留原文、来源和独立记录编号；教师补充规则后可随时修改。</p>
    </div>
    <select v-model="s.planId" aria-label="数据版本" :disabled="s.busy" @change="replace = false">
      <option v-for="p in activePlans" :key="p.id" :value="p.id">{{ p.name }}</option>
    </select>
  </div>
  <p v-if="!courses(s.planId).length" class="notice">
    当前版本暂无课程数据。{{ activePlans.find((p) => p.id === s.planId)?.directionRule }}
  </p>
  <section class="panel">
    <div class="section-heading">
      <h2>标准表格导入</h2>
      <span class="muted">UTF-8 CSV · 单文件不超过5MB · 校验失败整批回滚</span>
    </div>
    <div class="toolbar">
      <select v-model="uploadKind" aria-label="导入类型" :disabled="s.busy" @change="replace = false">
        <option value="courses">课程表</option>
        <option value="prerequisites">先修关系表</option>
      </select>
      <input type="file" accept=".csv,text/csv" aria-label="选择CSV文件" @change="file = $event.target.files[0]" />
      <label v-if="uploadKind === 'courses'" class="inline">
        <input v-model="replace" type="checkbox" />
        替换当前版本
      </label>
      <button class="primary" :disabled="!file || s.busy" @click="upload">导入表格</button>
      <a class="button secondary" :href="`/api/plans/${s.planId}/export/${uploadKind}?template=true`">下载模板</a>
      <a class="button ghost" :href="`/api/plans/${s.planId}/export/${uploadKind}`">导出当前数据</a>
    </div>
    <p class="small muted">
      课程代码允许为空或重复，id必须唯一。先修关系使用课程id绑定；不确定时留空并保留原文名称。替换课程会同时清除该版先修关系、课程对应和试调记录。
    </p>
  </section>
  <section class="panel">
    <div class="section-heading">
      <div class="tabs">
        <button
          :class="{ active: tab === 'courses' }"
          @click="tab = 'courses'; search = ''"
        >
          课程清单（{{ courses(s.planId).length }}）
        </button>
        <button
          :class="{ active: tab === 'prerequisites' }"
          @click="tab = 'prerequisites'; search = ''"
        >
          先修关系
        </button>
      </div>
      <button class="primary" @click="edit()">＋ {{ tab === 'courses' ? '新增课程' : '新增关系' }}</button>
    </div>
    <div class="toolbar">
      <input v-model="search" type="search" placeholder="名称、代码或编号" aria-label="数据搜索" />
      <label v-if="tab === 'prerequisites'" class="inline">
        <input v-model="onlyUnresolved" type="checkbox" />
        仅看待绑定项
      </label>
        <template v-if="tab === 'prerequisites' && onlyUnresolved && s.analysis">
          <button v-for="p in activePlans" :key="p.id" class="link" :disabled="p.id === s.planId || s.busy"
                  @click="s.planId = p.id; replace = false; search = ''">
            {{ p.versionLabel }} 版待绑定 {{ p.id === s.request.oldPlanId ? s.analysis.unresolvedOld : s.analysis.unresolvedNew }} 条
          </button>
        </template>
      <span v-if="tab === 'prerequisites'" class="small muted">名称绑定用于解析原文，不额外推断未记录关系。</span>
    </div>
    <div class="table-wrap">
      <table v-if="tab === 'courses'">
        <thead>
          <tr>
            <th>课程名称 / 编号</th>
            <th>学分 / 时间</th>
            <th>修读分组</th>
            <th>来源</th>
            <th class="row-actions">操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="c in rows" :key="c.id">
            <td>
              <strong>{{ c.name }}</strong>
              <small>{{ c.code || '代码为空' }} · {{ c.id }}</small>
            </td>
            <td>
              {{ c.credits }} 学分 · 第{{ c.semester || '?' }}学期
              <small>
                {{ periods[c.period] }}
                <template v-if="c.creditSemester">· 学分归第{{ c.creditSemester }}学期</template>
              </small>
            </td>
            <td>
              {{ c.selectionGroup }}
              <small>{{ c.included ? '计入学分范围' : '不计入总学分' }} · {{ c.module }}</small>
            </td>
            <td>
              {{ c.source }}
              <small v-if="c.sourcePage">PDF第{{ c.sourcePage }}页</small>
            </td>
            <td class="row-actions"><button class="link" @click="edit(c)">编辑</button></td>
          </tr>
        </tbody>
      </table>
      <table v-else>
        <thead>
          <tr>
            <th>先修项原文 → 绑定课程</th>
            <th>后续课程原文 → 绑定课程</th>
            <th>状态</th>
            <th>来源</th>
            <th class="row-actions">操作</th>
          </tr>
        </thead>
        <tbody>
          <tr v-for="e in edges" :key="e.id">
            <td>
              <strong>{{ e.fromName }}</strong>
              <small>{{ course(e.fromId)?.name || '待绑定' }}</small>
            </td>
            <td>
              <strong>{{ e.toName }}</strong>
              <small>{{ course(e.toId)?.name || '待绑定' }}</small>
            </td>
            <td>
              <span class="badge" :class="!e.enabled ? 'UNCHANGED' : e.fromId && e.toId ? 'ADDED' : 'PENDING'">
                {{ !e.enabled ? '已停用' : e.fromId && e.toId ? '已绑定' : '待绑定' }}
              </span>
            </td>
            <td>
              {{ e.source }}
              <small>PDF第{{ e.sourcePage }}页</small>
            </td>
            <td class="row-actions"><button class="link" @click="edit(e)">编辑 / 绑定</button></td>
          </tr>
        </tbody>
      </table>
      <p v-if="!(tab === 'courses' ? rows : edges).length" class="empty">当前筛选范围内没有匹配记录。</p>
    </div>
  </section>
  <RecordEditor
    v-if="editing"
    :item="editing"
    :fresh="isNew"
    :courses="courses(s.planId)"
    :busy="s.busy"
    :error="s.error"
    @close="editing = null"
    @save="save"
  />
</template>
