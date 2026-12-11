<template>
  <div ref="container" class="traffic-chart"></div>
</template>

<script setup lang="ts">
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import * as echarts from 'echarts/core'
import { LineChart } from 'echarts/charts'
import { GridComponent, TooltipComponent } from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'
import type { TrafficPoint } from '@/types'
import { formatBytes } from '@/utils/format'

echarts.use([LineChart, GridComponent, TooltipComponent, CanvasRenderer])

const props = defineProps<{
  points: TrafficPoint[]
}>()

const container = ref<HTMLDivElement>()
let chart: ReturnType<typeof echarts.init> | null = null

function render() {
  if (!container.value) return
  if (!chart) {
    chart = echarts.init(container.value)
  }
  chart.setOption({
    grid: { left: 8, right: 8, top: 24, bottom: 8, containLabel: true },
    tooltip: {
      trigger: 'axis',
      valueFormatter: (value: unknown) => formatBytes(Number(value)),
      backgroundColor: 'rgba(25, 28, 27, 0.92)',
      borderWidth: 0,
      textStyle: { color: '#ffffff', fontSize: 12 }
    },
    legend: {
      right: 0,
      top: 0,
      icon: 'roundRect',
      itemWidth: 10,
      itemHeight: 10,
      textStyle: { color: '#8b9694', fontSize: 12 }
    },
    xAxis: {
      type: 'category',
      data: props.points.map((point) => point.day.slice(5)),
      boundaryGap: false,
      axisLine: { show: false },
      axisTick: { show: false },
      axisLabel: { color: '#8b9694', fontSize: 11 }
    },
    yAxis: {
      type: 'value',
      splitLine: { lineStyle: { color: 'rgba(190, 201, 198, 0.25)' } },
      axisLabel: {
        color: '#8b9694',
        fontSize: 11,
        formatter: (value: number) => formatBytes(value)
      }
    },
    series: [
      {
        name: '下行',
        type: 'line',
        smooth: true,
        symbol: 'none',
        data: props.points.map((point) => point.outBytes),
        lineStyle: { width: 2.5, color: '#006a60' },
        areaStyle: { color: 'rgba(0, 106, 96, 0.10)' }
      },
      {
        name: '上行',
        type: 'line',
        smooth: true,
        symbol: 'none',
        data: props.points.map((point) => point.inBytes),
        lineStyle: { width: 2.5, color: '#456179' },
        areaStyle: { color: 'rgba(69, 97, 121, 0.08)' }
      }
    ]
  })
}

function resize() {
  chart?.resize()
}

onMounted(() => {
  render()
  window.addEventListener('resize', resize)
})

onBeforeUnmount(() => {
  window.removeEventListener('resize', resize)
  chart?.dispose()
  chart = null
})

watch(() => props.points, render, { deep: true })
</script>

<style scoped>
.traffic-chart {
  width: 100%;
  height: 280px;
}
</style>
