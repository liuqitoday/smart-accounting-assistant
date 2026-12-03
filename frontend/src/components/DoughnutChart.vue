<template>
  <canvas
    ref="canvas"
    role="img"
    :aria-label="label"
    @pointermove="previewSlice"
    @pointerleave="leaveChart"
    @click="activateSlice"
  />
</template>

<script setup lang="ts">
import { nextTick, onActivated, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { ArcElement, Chart, DoughnutController, Tooltip } from 'chart.js'
import { chartCanvasOptions, seriesColors } from '@/utils/chartTheme'

Chart.register(ArcElement, DoughnutController, Tooltip)

const props = defineProps<{
  label: string
  series: ReadonlyArray<{ label: string; value: number; displayValue: string }>
  activeIndex: number | null
}>()
const emit = defineEmits<{
  preview: [index: number | null]
  activate: [index: number | null]
}>()
const canvas = ref<HTMLCanvasElement | null>(null)
let chart: Chart<'doughnut', number[], string> | undefined

function renderChart(): void {
  const labels = props.series.map(item => item.label)
  const values = props.series.map(item => item.value)
  const colors = seriesColors(values.length)
  if (chart) {
    chart.setActiveElements([])
    chart.tooltip?.setActiveElements([], { x: 0, y: 0 })
    chart.data.labels = labels
    const dataset = chart.data.datasets[0]
    dataset.data = values
    dataset.backgroundColor = colors
    dataset.hoverBackgroundColor = colors
    chart.update('none')
  } else if (canvas.value) {
    chart = new Chart(canvas.value, {
      type: 'doughnut',
      data: {
        labels,
        datasets: [{
          data: values,
          backgroundColor: colors,
          hoverBackgroundColor: colors,
          borderColor: '#FFFDF8',
          hoverBorderColor: '#FFFDF8',
          borderWidth: 2,
          hoverOffset: 6
        }]
      },
      options: {
        ...chartCanvasOptions,
        events: [],
        plugins: {
          legend: { display: false },
          tooltip: { callbacks: { label: item => props.series[item.dataIndex]?.displayValue ?? '' } }
        }
      }
    })
  }
  if (props.activeIndex !== null) showActiveSlice()
}

function showActiveSlice(): void {
  if (!chart) return
  const index = props.activeIndex
  const segment = index === null ? undefined : chart.getDatasetMeta(0).data[index]
  const activeElements = index === null || !segment ? [] : [{ datasetIndex: 0, index }]
  chart.setActiveElements(activeElements)
  chart.tooltip?.setActiveElements(activeElements, segment?.tooltipPosition(true) ?? { x: 0, y: 0 })
  chart.render()
}

function indexAt(event: MouseEvent): number | null {
  return chart?.getElementsAtEventForMode(event, 'nearest', { intersect: true }, false)[0]?.index ?? null
}

function previewSlice(event: PointerEvent): void {
  if (event.pointerType === 'mouse') emit('preview', indexAt(event))
}

function leaveChart(event: PointerEvent): void {
  if (event.pointerType === 'mouse') emit('preview', null)
}

function activateSlice(event: MouseEvent): void {
  emit('activate', indexAt(event))
}

onMounted(renderChart)
onActivated(() => void nextTick(() => {
  chart?.resize()
  showActiveSlice()
}))
onBeforeUnmount(() => chart?.destroy())
watch([() => props.series, () => props.activeIndex], ([series], [previousSeries]) => {
  if (series === previousSeries) showActiveSlice()
  else renderChart()
}, { flush: 'post' })
</script>
