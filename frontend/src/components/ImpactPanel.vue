<script setup>
import { computed } from 'vue'
import { s, course, activePlans } from '../store'
import { statuses } from '../domain'
const scopes = computed(() => {
  if (!s.impact) return []
  if (s.impact.changeStatus !== 'SINGLE')
    return [
      ['旧版关联范围', s.impact.oldImpact],
      ['新版关联范围', s.impact.newImpact],
    ]
  const planId = course(s.focusId)?.planId
  const plan = activePlans.value.find((p) => p.id === planId)
  return [
    [
      (plan?.versionLabel || '') + '版关联范围',
      planId === s.request.oldPlanId ? s.impact.oldImpact : s.impact.newImpact,
    ],
  ]
})
</script>
<template>
  <aside v-if="s.impact" id="impact-panel" class="panel impact-panel" tabindex="-1" :aria-label="course(s.focusId)?.name + '的关联影响'">
    <div class="section-heading">
      <div>
        <span class="eyebrow">CHANGE IMPACT</span>
        <h2>{{ course(s.focusId)?.name }}</h2>
      </div>
      <button
        class="ghost"
        @click="s.impact = null; s.focusId = ''"
        aria-label="关闭影响分析"
      >
        关闭
      </button>
    </div>
    <span class="badge" :class="s.impact.changeStatus">{{ statuses[s.impact.changeStatus] || '当前版本' }}</span>
    <p v-for="note in s.impact.notes" :key="note" class="small muted">{{ note }}</p>
    <section v-for="[title, list] in scopes" :key="title" class="impact-section">
      <h3>
        {{ title }}
        <span class="muted">{{ list.length }} 门后续课程</span>
      </h3>
      <p v-if="!list.length" class="empty small">当前已绑定关系中没有可展示路径。</p>
      <article v-for="n in list" :key="n.courseId" class="path-card">
        <div>
          <strong>{{ n.name }}</strong>
          <span class="badge" :class="n.orderConflict ? 'REMOVED' : 'UNCHANGED'">
            {{ n.orderConflict ? '存在规则冲突' : `${n.distance}级关联` }}
          </span>
        </div>
        <p class="path">{{ n.pathNames.join(' → ') }}</p>
        <p class="small muted">{{ n.reason }}</p>
      </article>
    </section>
  </aside>
</template>
