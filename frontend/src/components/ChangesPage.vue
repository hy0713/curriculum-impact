<script setup>
import { computed, ref } from 'vue'
import { s, chooseCourse, activePlans } from '../store'
import { periods, statuses, correspondenceTypes, searchKey, matchesCourse } from '../domain'
import ImpactPanel from './ImpactPanel.vue'
const status = ref('ALL'),
  search = ref('')
const order = Object.keys(statuses)
const rows = computed(() => {
  const query = searchKey(search.value)
  const matches = (c) => matchesCourse(c, query)
  return (s.analysis?.changes || [])
    .filter(
      (row) =>
        (status.value === 'ALL' || row.status === status.value) &&
        (row.oldCourses.some(matches) || row.newCourses.some(matches)),
    )
    .sort((a, b) => order.indexOf(a.status) - order.indexOf(b.status))
})
const sum = (list) => list.reduce((n, c) => n + Number(c.credits), 0)
</script>
<template>
  <div class="page-title">
    <div>
      <span class="eyebrow">CURRICULUM VERSION CHANGES</span>
      <h1>课程变更清单</h1>
      <p>按两版目录展示课程变化，整合、拆分和重组按对应组比较，各版依赖独立分析。</p>
    </div>
  </div>
  <div class="content-with-aside" :class="{ 'has-aside': s.impact }">
    <section class="panel">
      <div class="toolbar">
        <input v-model="search" type="search" placeholder="名称、代码或编号" aria-label="变更搜索" />
        <select v-model="status" aria-label="变更状态">
          <option value="ALL">全部变化</option>
          <option v-for="(text, key) in statuses" :key="key" :value="key">{{ text }}</option>
        </select>
        <span class="muted">{{ rows.length }} 个对应项</span>
      </div>
      <div class="table-wrap">
        <table>
          <thead>
            <tr>
              <th>变化类型</th>
              <th v-for="plan in activePlans" :key="plan.id">{{ plan.versionLabel }}版</th>
              <th>变化与依据</th>
              <th class="row-actions">操作</th>
            </tr>
          </thead>
          <tbody>
            <tr v-for="r in rows" :key="r.id">
              <td>
                <span class="badge" :class="r.status">{{ statuses[r.status] }}</span>
                <small v-if="r.status !== 'PENDING'">{{ correspondenceTypes[r.correspondenceType] }}</small>
              </td>
              <td v-for="(side, index) in [r.oldCourses, r.newCourses]" :key="index">
                <article v-for="c in side" :key="c.id" class="group-course">
                  <strong>{{ c.name }}</strong>
                  <small>
                    {{ c.credits }}学分 · 第{{ c.semester || '?' }}学期
                    <br />
                    {{ periods[c.period] }}
                  </small>
                </article>
                <small v-if="side.length > 1">组内条目合计 {{ sum(side) }} 学分</small>
                <span v-if="!side.length">—</span>
              </td>
              <td>
                <span v-for="f in r.changes" :key="f" class="tag">{{ f }}</span>
                <details v-if="r.evidence">
                  <summary class="link">查看对应依据</summary>
                  <p class="small muted">{{ r.evidence }}</p>
                </details>
                <small v-if="r.correspondenceType === 'RESTRUCTURED'">备选条目合计不等于毕业修读要求。</small>
                <small v-if="r.status === 'PENDING'">需核对另一版目录，暂不判断增删。</small>
              </td>
              <td class="row-actions"><button class="link" @click="chooseCourse((r.newCourse || r.oldCourse).id)">查看影响 →</button></td>
            </tr>
          </tbody>
        </table>
        <p v-if="!rows.length" class="empty">没有符合条件的课程。</p>
      </div>
    </section>
    <ImpactPanel />
  </div>
</template>
