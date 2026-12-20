<template>
  <div ref="el" :style="{ height }"></div>
</template>

<script setup>
import { ref, onMounted, onBeforeUnmount, watch, nextTick } from 'vue'
import * as echarts from 'echarts'

const props = defineProps({
  option: { type: Object, default: () => ({}) },
  height: { type: String, default: '300px' }
})

const el = ref(null)
let chart = null
let ro = null
const resize = () => chart && chart.resize()

onMounted(async () => {
  await nextTick()
  if (!el.value) return
  chart = echarts.init(el.value)
  chart.setOption(props.option || {})
  window.addEventListener('resize', resize)
  ro = new ResizeObserver(resize)
  ro.observe(el.value)
})

watch(() => props.option, (opt) => {
  if (chart && opt) chart.setOption(opt, true)
}, { deep: true })

onBeforeUnmount(() => {
  window.removeEventListener('resize', resize)
  if (ro) { ro.disconnect(); ro = null }
  if (chart) { chart.dispose(); chart = null }
})
</script>