<script setup>
import { computed, ref } from 'vue'
import { s, courses, activePlans, activeMajor, coursePlans, canCompare } from '../store'
import Icon from './Icon.vue'

const hover = ref(0)
const series = computed(() =>
  [s.analysis?.oldCredits, s.analysis?.newCredits].filter(Boolean).map((data) => ({
    name: activePlans.value.find((p) => p.id === data.planId)?.versionLabel,
    values: data.semesters.map((term) => term.credits),
  })),
)
const ceiling = computed(() => Math.max(10, Math.ceil(Math.max(...series.value.flatMap((x) => x.values)) / 10) * 10))
const coverage = computed(() => coursePlans.value.at(-1)?.id === s.request.newPlanId
  ? s.analysis?.newCoverage : s.analysis?.oldCoverage)
const stats = computed(() => {
  const a = s.analysis
  const latest = coursePlans.value.at(-1)
  const errors = (latest?.id === s.request.newPlanId ? a?.newConflicts : a?.oldConflicts) || []
  return [
    { icon: 'data', page: 'data', title: '课程总数', value: latest ? courses(latest.id).length : 0,
      unit: latest ? latest.versionLabel + ' 版' : '无课程数据', plan: latest?.id },
    { icon: 'changes', page: 'changes', title: '已识别变更',
      value: canCompare.value ? a?.changes.filter((c) => c.status === 'CHANGED').length : '—', unit: '对应组' },
    { icon: 'graph', page: 'data', title: '先修待绑定', value: a ? a.unresolvedNew + a.unresolvedOld : null,
      unit: canCompare.value ? '条（两版合计）' : '条关系', plan: a?.unresolvedNew ? s.request.newPlanId : a?.unresolvedOld ? s.request.oldPlanId : latest?.id,
      unbound: true },
    { icon: 'alert', page: 'graph', title: '顺序与循环冲突',
      value: coverage.value?.boundEdges ? errors.filter((x) => x.severity === 'ERROR').length : null,
      unit: latest ? latest.versionLabel + ' 版' : '无课程数据', plan: latest?.id },
  ]
})
function openStat(item) {
  if (item.plan) s.planId = item.plan
  if (item.page === 'graph') s.focusId = ''
  s.showUnbound = !!item.unbound
  s.page = item.page
}
</script>
<template>
  <section class="banner">
    <div>{{ activePlans.map((p) => p.versionLabel + ' 版').join('　→　') }}</div>
    <h1>{{ activeMajor }}</h1>
    <p>
      {{
        canCompare
          ? '对比两版培养方案，查看课程变更对先修顺序和学分分布的影响。'
          : '检查已录入的课程安排与学期学分，试调后再修订。'
      }}
    </p>
    <button :disabled="!coursePlans.length" @click="s.page = 'schedule'">
      打开课程试调表
      <Icon name="arrow" />
    </button>
    <svg viewBox="0 0 480 215" aria-hidden="true" class="campus">
      <defs>
        <pattern id="windows" width="19" height="27" patternUnits="userSpaceOnUse">
          <path d="M3 24V5h8v19" fill="#aed5ff" fill-opacity=".28" stroke="none" />
        </pattern>
        <g id="pine"><path d="M0 0v-35m-10 22 10-35 10 35Z" fill="#296bca" /></g>
        <g id="wing">
          <path d="M0 0v-90h115V0" fill="url(#windows)" />
          <path d="M-4-90h123v-5H-4zM0-83h115M0-6h115" />
        </g>
      </defs>
      <circle cx="271" cy="143" r="127" fill="#9accff" opacity=".13" />
      <g stroke="#c1e1ff" fill="none" opacity=".8" stroke-linejoin="round" stroke-width="1.3">
        <path d="M5 201h466M25 207h300m15 0h114M50 98h94m210-26h98M88 70h90M300 38h65" />
        <g transform="translate(255 200)">
          <use href="#wing" x="-201" />
          <use href="#wing" x="86" />
          <path
            d="M-86 0v-105H86V0M-97-105l97-48 97 48zM-76-110l76-36 76 36zM-89-100H89M-86-94H86M-90-10H90M-94-5H94M0-153v-38l32 9-32 7"
          />
          <circle cy="-124" r="8" />
          <path d="M0-129v6l5 1" />
          <path
            v-for="i in 6"
            :key="i"
            :transform="'translate(' + (i * 30 - 105) + ')'"
            d="M-8-93H8v4H5v74h3v4H-8v-4h3v-74h-3z"
            fill="#b7dbff"
            fill-opacity=".25"
          />
          <use v-for="x in [-226, -207, -129, -109, 111, 127, 201]" :key="x" href="#pine" :x="x" />
        </g>
        <path d="M92 40q8 0 11 5 4-6 12-6m6 12q7 0 10 5 4-6 11-6m241-9q9 0 13 5 4-6 11-6" />
      </g>
    </svg>
  </section>
  <div class="stats">
    <button v-for="item in stats" :key="item.title" @click="openStat(item)">
      <span class="tile"><Icon :name="item.icon" /></span>
      <span>
        {{ item.title }}
        <span class="figure">
          <b>{{ item.value ?? '—' }}</b>
          {{ item.unit }}
        </span>
      </span>
    </button>
  </div>
  <p v-if="coverage?.courses" class="coverage-line">
    <strong>{{ coursePlans.at(-1)?.versionLabel }} 版先修覆盖</strong>
    {{ coverage.linkedCourses }} / {{ coverage.courses }} 门课程 · {{ coverage.boundEdges }} 条已绑定关系
    <span>{{ coverage.boundEdges ? '未覆盖课程需另行核实。' : '暂无可检查关系，无法判断先修顺序。' }}</span>
  </p>
  <div class="dashboard">
    <section class="panel">
      <div class="section-heading">
        <h2>学期学分分布</h2>
        <button class="link" @click="s.page = 'credits'">
          查看明细
          <Icon name="arrow" />
        </button>
      </div>
      <div class="legends">
        <span v-for="line in series" :key="line.name">{{ line.name }} 版</span>
        <small>按当前选择统计已分配学分</small>
      </div>
      <div class="plot" v-if="series.length">
        <div v-for="i in 5" :key="i" class="gridline" :style="{ '--level': (5 - i) * 25 + '%' }">
          <span>{{ (ceiling * (5 - i)) / 4 }}</span>
        </div>
        <button
          v-for="i in 8"
          :key="i"
          @mouseenter="hover = i"
          @mouseleave="hover = 0"
          @focus="hover = i"
          @blur="hover = 0"
          @click="s.page = 'credits'"
          :aria-label="'第' + i + '学期 ' + series.map((l) => l.name + '版 ' + l.values[i - 1] + ' 学分').join('，')"
        >
          <i v-for="line in series" :key="line.name" :style="{ '--credits': (line.values[i - 1] * 100) / ceiling + '%' }" />
          <span>第{{ i }}学期</span>
          <b v-if="hover === i">{{ series.map((l) => l.values[i - 1]).join(' / ') }}</b>
        </button>
      </div>
    </section>
    <section class="panel shortcuts">
      <h2>常用操作</h2>
      <button
        v-for="[id, title, detail] in [
          ['revision', '创建修订草稿', '从原版或已定版方案开始'],
          ['mapping', '核对课程对应', '检查整合、拆分和名称变化'],
          ['graph', '查看先修关系', '追踪受影响的后续课程'],
        ]"
        :key="id"
        @click="s.page = id"
      >
        <span class="tile"><Icon :name="id" /></span>
        <span>
          {{ title }}
          <small>{{ detail }}</small>
        </span>
        <Icon name="arrow" />
      </button>
    </section>
  </div>
  <section class="panel">
    <div class="section-heading">
      <h2>培养方案版本</h2>
      <button v-if="canCompare && s.analysis" class="link" @click="s.page = 'mapping'">
        未对应课程 {{ s.analysis.changes.filter((c) => c.status === 'PENDING').length }} 门
        <Icon name="arrow" />
      </button>
    </div>
    <details v-for="p in activePlans" :key="p.id" class="plan-card">
      <summary>
        {{ p.versionLabel }} 版　{{
          courses(p.id).length ? courses(p.id).length + ' 条具体课程记录' : '暂无课程数据'
        }}　毕业学分要求 {{ p.graduationCredits }}
      </summary>
      <p>{{ p.source }}</p>
      <small>{{ p.directionRule }}</small>
    </details>
  </section>
</template>
