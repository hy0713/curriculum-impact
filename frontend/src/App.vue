<script setup>
import { computed, defineAsyncComponent, onMounted, watch } from 'vue'
import {
  s,
  initialize,
  exportReport,
  action,
  refresh,
  activePlans,
  activeMajor,
  majors,
  selectMajor,
  canCompare,
} from './store'
import Overview from './components/OverviewPage.vue'
import Icon from './components/Icon.vue'

const pages = {
  overview: ['分析概览', 'Overview', Overview],
  revision: ['培养方案修订', 'Revision', defineAsyncComponent(() => import('./components/RevisionPage.vue'))],
  schedule: ['课程试调表', 'Interactive planner', defineAsyncComponent(() => import('./components/SchedulePage.vue'))],
  mapping: ['课程对应', 'Course mapping', defineAsyncComponent(() => import('./components/MappingPage.vue'))],
  changes: ['版本差异', 'Version changes', defineAsyncComponent(() => import('./components/ChangesPage.vue'))],
  graph: ['先修关系', 'Dependencies', defineAsyncComponent(() => import('./components/GraphPage.vue'))],
  credits: ['学期学分', 'Credit comparison', defineAsyncComponent(() => import('./components/CreditsPage.vue'))],
  data: ['数据管理', 'Source data', defineAsyncComponent(() => import('./components/DataPage.vue'))],
}
const current = computed(() => pages[s.page])
const versions = computed(() => activePlans.value.map((p) => p.versionLabel).join(' → '))
watch(
  () => s.page,
  () => window.scrollTo(0, 0),
)
onMounted(initialize)
</script>
<template>
  <aside class="sidebar">
    <a class="brand" href="#" @click.prevent="s.page = 'overview'">
      <svg viewBox="0 0 40 40" width="40" fill="none" aria-hidden="true">
        <rect width="40" height="40" rx="12" fill="#2061dc" />
        <path d="M7 12q7-1 11 3v15q-4-4-11-3z" fill="white" />
        <path d="M22 15q4-4 11-3v15q-7-1-11 3z" fill="#a4d4ff" />
        <path d="m20 6 3 4-3 4-3-4z" fill="white" />
      </svg>
      <span>
        课序
        <small>课程变更影响分析</small>
      </span>
    </a>
    <nav aria-label="主要功能">
      <template v-for="([label, english], id) in pages" :key="id">
        <small v-if="id === 'overview'">工作台</small>
        <small v-if="id === 'mapping'">分析与核对</small>
        <button
          :class="{ active: s.page === id }"
          :aria-current="s.page === id ? 'page' : null"
          :aria-label="label + ' ' + english"
          @click="s.page = id"
        >
          <Icon :name="id" />
          {{ label }}
        </button>
      </template>
    </nav>
    <div class="source" v-if="activeMajor">
      <Icon name="book" />
      <div>
        {{ activeMajor }}
        <small>{{ versions }}</small>
      </div>
    </div>
  </aside>
  <main>
    <header class="topbar">
      <div>
        培养方案
        <span>/</span>
        <strong>{{ current[0] }}</strong>
      </div>
      <div v-if="s.page !== 'revision'" class="actions">
        <select
          v-if="majors.length"
          aria-label="培养方案专业"
          :value="activeMajor"
          :disabled="s.busy"
          @change="selectMajor($event.target.value)"
        >
          <option v-for="m in majors" :key="m">{{ m }}</option>
        </select>
        <button
          class="secondary"
          aria-label="刷新数据"
          title="刷新数据"
          :disabled="s.busy"
          @click="action(refresh, '数据已刷新')"
        >
          <Icon name="refresh" />
        </button>
        <button
          class="primary"
          aria-label="导出分析报告 ↗"
          :disabled="!s.analysis || s.busy || s.analysisBusy"
          @click="exportReport"
        >
          <Icon name="export" />
          导出分析报告
        </button>
      </div>
    </header>
    <div class="content">
      <div v-if="s.error" role="alert" class="notice error global-error">
        {{ s.error }}
        <button class="ghost" @click="s.error = ''">关闭</button>
      </div>
      <section v-if="s.loading" class="empty">正在读取培养方案…</section>
      <section v-else-if="!s.workspace.plans.length" class="panel empty">
        <h2>未读取到培养方案</h2>
        <button class="secondary" @click="initialize">重试连接</button>
      </section>
      <section v-else-if="!canCompare && ['mapping', 'changes'].includes(s.page)" class="panel empty">
        <h2>当前只有一个版本具备课程数据</h2>
        <p>已录入的课程可用于试调、修订和学分统计。跨版本差异需两版课程数据。</p>
        <button class="secondary" @click="s.page = 'data'">查看课程数据</button>
      </section>
      <component v-else :is="current[2]" :key="activeMajor" />
    </div>
    <div v-if="s.toast" class="toast" role="status">
      <Icon name="check" />
      {{ s.toast }}
    </div>
  </main>
</template>
