<template>
  <div v-loading="loading">
    <el-row :gutter="20">
      <el-col :span="6"><el-card shadow="hover"><div class="stat-box"><div class="stat-num">{{ stats.userCount || 0 }}</div><div class="stat-label">注册用户</div></div></el-card></el-col>
      <el-col :span="6"><el-card shadow="hover"><div class="stat-box"><div class="stat-num">{{ stats.analysisCount || 0 }}</div><div class="stat-label">分析次数</div></div></el-card></el-col>
      <el-col :span="6"><el-card shadow="hover"><div class="stat-box"><div class="stat-num">{{ stats.todayAnalysis || 0 }}</div><div class="stat-label">今日分析</div></div></el-card></el-col>
      <el-col :span="6"><el-card shadow="hover"><div class="stat-box"><div class="stat-num">{{ stats.knowledgeCount || 0 }}</div><div class="stat-label">知识库文档</div></div></el-card></el-col>
    </el-row>

    <el-card style="margin-top: 20px">
      <template #header><span>用户增长趋势（近7天）</span></template>
      <BaseChart :option="userGrowthOption" height="300px" />
    </el-card>

    <div style="margin-top: 20px; display: flex; justify-content: space-between; align-items: center">
      <span style="font-size: 16px; font-weight: bold">运行趋势</span>
      <el-radio-group v-model="days" @change="loadTrends">
        <el-radio-button :value="7">近7天</el-radio-button>
        <el-radio-button :value="30">近30天</el-radio-button>
      </el-radio-group>
    </div>

    <el-row :gutter="20" style="margin-top: 12px">
      <el-col :span="12">
        <el-card>
          <template #header><span>每日分析请求量</span></template>
          <BaseChart :option="analysisOption" height="300px" />
        </el-card>
      </el-col>
      <el-col :span="12">
        <el-card>
          <template #header><span>系统API调用开销（AI Token 消耗）</span></template>
          <BaseChart :option="tokenOption" height="300px" />
        </el-card>
      </el-col>
    </el-row>

    <el-card style="margin-top: 20px">
      <template #header><span>知识库文档调用频率</span></template>
      <el-row :gutter="20">
        <el-col :span="12">
          <div class="sub-title">每日检索次数（一次对话计 1 次）</div>
          <BaseChart :option="retrievalOption" height="300px" />
        </el-col>
        <el-col :span="12">
          <div class="sub-title">文档检索排行（Top 10）</div>
          <BaseChart :option="rankingOption" height="300px" />
        </el-col>
      </el-row>
    </el-card>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { getDashboard, getStats, getStatsTrends } from '../../api/admin'
import BaseChart from '../../components/BaseChart.vue'

const loading = ref(false)
const stats = ref({})
const days = ref(30)
const trends = ref({ analysisTrend: [], retrievalTrend: [], retrievalRanking: [], tokenTrend: [] })

onMounted(async () => {
  loading.value = true
  try {
    const [dashRes, statsRes, trendsRes] = await Promise.all([getDashboard(), getStats(), getStatsTrends(days.value)])
    stats.value = { ...dashRes.data, ...statsRes.data }
    trends.value = trendsRes.data
  } finally {
    loading.value = false
  }
})

async function loadTrends() {
  const res = await getStatsTrends(days.value)
  trends.value = res.data
}

function trendOption(arr, series) {
  const multi = series.length > 1
  return {
    tooltip: { trigger: 'axis' },
    legend: multi ? { bottom: 0 } : undefined,
    grid: { left: 45, right: 20, top: 20, bottom: multi ? 40 : 30 },
    xAxis: { type: 'category', data: arr.map(d => d.date.slice(5)) },
    yAxis: { type: 'value' },
    series: series.map(s => ({
      name: s.name, type: 'line', smooth: true,
      data: arr.map(d => d[s.key]),
      itemStyle: { color: s.color },
      areaStyle: s.area ? { opacity: 0.25 } : undefined
    }))
  }
}

const userGrowthOption = computed(() =>
  trendOption(stats.value.userGrowth || [], [{ key: 'count', name: '用户数', color: '#409eff', area: true }]))

const analysisOption = computed(() =>
  trendOption(trends.value.analysisTrend || [], [{ key: 'count', name: '分析次数', color: '#409eff', area: true }]))

const retrievalOption = computed(() =>
  trendOption(trends.value.retrievalTrend || [], [{ key: 'count', name: '检索次数', color: '#67c23a', area: true }]))

const tokenOption = computed(() =>
  trendOption(trends.value.tokenTrend || [], [
    { key: 'totalTokens', name: '总消耗', color: '#e6a23c', area: true },
    { key: 'promptTokens', name: '提示', color: '#409eff' },
    { key: 'completionTokens', name: '生成', color: '#67c23a' }
  ]))

const rankingOption = computed(() => {
  const r = [...(trends.value.retrievalRanking || [])].reverse()
  return {
    tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
    grid: { left: 120, right: 30, top: 20, bottom: 30 },
    xAxis: { type: 'value' },
    yAxis: { type: 'category', data: r.map(x => x.title) },
    series: [{ type: 'bar', data: r.map(x => x.count), itemStyle: { color: '#409eff' } }]
  }
})
</script>

<style scoped>
.stat-box { text-align: center; padding: 10px 0; }
.stat-num { font-size: 32px; font-weight: bold; color: #409eff; }
.stat-label { font-size: 14px; color: #999; margin-top: 8px; }
.sub-title { font-size: 14px; color: #666; margin-bottom: 8px; }
</style>