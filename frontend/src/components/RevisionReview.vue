<script setup>
defineProps({ review: { type: Object, required: true }, parentCredits: Object })
const statuses = { ADDED: '新增', REMOVED: '删除', CHANGED: '修改' }
</script>

<template>
  <section class="panel">
    <div class="section-heading">
      <h2>校验和变更对比</h2>
      <span class="badge" :class="review.blockers.length ? 'REMOVED' : review.coverage?.boundEdges === 0 ? 'PENDING' : 'UNCHANGED'">
        {{ review.blockers.length ? `${review.blockers.length} 项阻止定版`
          : review.coverage?.boundEdges === 0 ? '缺少可检查关系' : '已通过明确规则检查' }}
      </span>
    </div>
    <p v-if="review.coverage" class="small muted">
      先修关系覆盖 {{ review.coverage.linkedCourses }} / {{ review.coverage.courses }} 门课程，
      {{ review.coverage.boundEdges }} 条已绑定，{{ review.coverage.unresolved }} 条待绑定。未覆盖课程需另行核实。
    </p>
    <ul v-if="review.blockers.length" class="revision-findings">
      <li v-for="item in review.blockers" :key="`${item.id}-${item.kind}`">{{ item.message }}</li>
    </ul>
    <details v-if="review.warnings.length">
      <summary>待核实项与学分提示（{{ review.warnings.length }}）</summary>
      <ul class="revision-findings">
        <li v-for="(warning, i) in review.warnings" :key="i">{{ warning }}</li>
      </ul>
    </details>
    <details
      v-for="[title, items] in [
        ['新增检查项', review.introduced],
        ['已消除检查项', review.resolved],
      ]"
      v-show="items.length"
      :key="title"
    >
      <summary>{{ title }}（{{ items.length }}）</summary>
      <ul class="revision-findings">
        <li v-for="(item, i) in items" :key="i">{{ item.message }}</li>
      </ul>
    </details>
    <details
      v-for="[title, items] in [
        ['课程变更', review.courses],
        ['先修关系变更', review.prerequisites],
      ]"
      :key="title"
      :open="items.length > 0 && title === '课程变更'"
    >
      <summary>{{ title }}（{{ items.length }}）</summary>
      <p v-if="!items.length" class="muted">无变更。</p>
      <div v-else class="table-wrap">
        <table>
          <thead>
            <tr>
              <th>项目</th>
              <th>变更</th>
              <th>字段</th>
              <th>基线</th>
              <th>修订</th>
            </tr>
          </thead>
          <tbody>
            <template v-for="item in items" :key="item.id">
              <tr v-for="(field, index) in item.fields" :key="field.field">
                <td v-if="index === 0" :rowspan="item.fields.length">{{ item.name }}</td>
                <td v-if="index === 0" :rowspan="item.fields.length">
                  <span class="badge" :class="item.status">{{ statuses[item.status] }}</span>
                </td>
                <td>{{ field.field }}</td>
                <td>{{ field.before || '—' }}</td>
                <td>{{ field.after || '—' }}</td>
              </tr>
            </template>
          </tbody>
        </table>
      </div>
    </details>
    <details>
      <summary>学期学分对比</summary>
      <p v-if="parentCredits" class="small muted">父稿定版时保留当时的选课。基线重算与修订使用本次选课，删去选修课也会改变基线重算值。</p>
      <div class="table-wrap">
        <table class="compact">
          <thead>
            <tr>
              <th>统计范围</th>
              <th v-for="i in 8" :key="i">第{{ i }}学期</th>
              <th>已分配合计</th>
              <th>未分配课程</th>
            </tr>
          </thead>
          <tbody>
            <tr
              v-for="[label, credits] in [
                ...(parentCredits ? [['父稿定版时', parentCredits]] : []),
                ['基线重算', review.beforeCredits],
                ['修订', review.afterCredits],
              ]"
              :key="label"
            >
              <th>{{ label }}</th>
              <td v-for="term in credits.semesters" :key="term.semester">{{ term.credits }}</td>
              <td>{{ credits.total }}</td>
              <td>{{ credits.unallocatedIds.length }}</td>
            </tr>
          </tbody>
        </table>
      </div>
    </details>
    <details v-if="review.impacts.length">
      <summary>可能受影响的后续课程</summary>
      <article v-for="(impact, i) in review.impacts" :key="i" class="path-card">
        <strong>{{ impact.scope }} · {{ impact.course }}</strong>
        <ul class="revision-findings">
          <li v-for="path in impact.paths" :key="path.courseId">{{ path.pathNames.join(' → ') }}</li>
        </ul>
      </article>
    </details>
  </section>
</template>

<style scoped>
details {
  margin: 0.75rem 0;
}
summary {
  cursor: pointer;
}
details .table-wrap {
  margin-top: 0.55rem;
  max-height: 23rem;
}
.revision-findings {
  padding-left: 1.5rem;
  margin: 0.65rem 0;
}
</style>
