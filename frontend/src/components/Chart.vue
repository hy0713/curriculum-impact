<script setup>
import { ref, onMounted, onBeforeUnmount, watch } from 'vue'
import { init, use } from 'echarts/core'
import { GraphChart, BarChart } from 'echarts/charts'
import { GridComponent, TooltipComponent, LegendComponent } from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'
use([GraphChart, BarChart, GridComponent, TooltipComponent, LegendComponent, CanvasRenderer])

const props = defineProps({ option: Object, label: String })
const emit = defineEmits(['course'])
const el = ref()
let chart
const observer = new ResizeObserver(([entry]) => {
  const { width, height } = entry.contentRect
  if (!width || !height || !el.value) return
  if (chart) return chart.resize({ width, height })
  chart = init(el.value, null, { width, height })
  chart.on('click', { dataType: 'node' }, (p) => emit('course', p.data.id))
  chart.setOption(props.option)
})
onMounted(() => observer.observe(el.value))
watch(
  () => props.option,
  (value) => chart?.setOption(value, true),
  { flush: 'post' },
)
onBeforeUnmount(() => {
  observer.disconnect()
  chart?.dispose()
})
</script>
<template><div ref="el" class="chart" role="img" :aria-label="label" /></template>
