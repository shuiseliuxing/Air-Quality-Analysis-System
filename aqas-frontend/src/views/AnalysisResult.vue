<template>
  <div class="analysis-page" v-loading="loading">
    <div v-if="data" class="analysis-content">
      <el-page-header @back="$router.back()" title="返回">
        <template #content>
          <span>分析报告 #{{ data.recordId }}</span>
          <el-tag v-if="data.reviewStatus === 'approved'" type="success" size="small" effect="plain" style="margin-left: 10px">已通过专业复核</el-tag>
          <el-tag v-else-if="data.reviewStatus === 'flagged'" type="warning" size="small" effect="plain" style="margin-left: 10px">专业复核提示</el-tag>
        </template>
        <template #extra>
          <div class="no-print" style="display: flex; gap: 8px">
            <el-button size="small" @click="handleExportMarkdown">导出 Markdown</el-button>
            <el-button size="small" type="primary" plain @click="handlePrint">打印 / 导出 PDF</el-button>
          </div>
        </template>
      </el-page-header>

      <el-alert v-if="data.reviewStatus === 'approved' && data.reviewNote" type="success" :closable="false" show-icon style="margin-top: 12px"
        title="专业复核说明" :description="data.reviewNote" />
      <el-alert v-else-if="data.reviewStatus === 'flagged'" type="warning" :closable="false" show-icon style="margin-top: 12px"
        title="专业复核提示（AI 分析存在偏差，请参考审核员批注）" :description="data.reviewNote || '该条分析记录已被审核员标记存在潜在偏差，请结合原始统计表参考。'" />

      <el-alert v-if="data.legacy" type="info" :closable="false" show-icon style="margin-top: 12px"
        title="该记录生成于早期版本，未保存室内外AQI拆分与天气快照，缺失指标以 -- 显示" />

      <el-row :gutter="20" style="margin-top: 20px">
        <el-col :span="8">
          <el-card shadow="hover">
            <div class="stat-card">
              <div class="stat-label">综合AQI</div>
              <div class="stat-value" :style="{ color: getAqiColor(data.overallAqi) }">{{ data.overallAqi }}</div>
              <div class="stat-desc">{{ getAqiLevel(data.overallAqi) }}</div>
            </div>
          </el-card>
        </el-col>
        <el-col :span="8">
          <el-card shadow="hover">
            <div class="stat-card">
              <div class="stat-label">室内AQI</div>
              <div class="stat-value" :style="{ color: getAqiColor(data.indoorAqi) }">{{ data.indoorAqi ?? '--' }}</div>
              <div class="stat-desc">{{ getAqiLevel(data.indoorAqi) }}</div>
            </div>
          </el-card>
        </el-col>
        <el-col :span="8">
          <el-card shadow="hover">
            <div class="stat-card">
              <div class="stat-label">室外AQI</div>
              <div class="stat-value" :style="{ color: getAqiColor(data.outdoorAqi) }">{{ data.outdoorAqi ?? '--' }}</div>
              <div class="stat-desc">{{ data.weather?.description || getAqiLevel(data.outdoorAqi) }}</div>
            </div>
          </el-card>
        </el-col>
      </el-row>

      <el-row :gutter="20" style="margin-top: 20px">
        <el-col :span="14">
          <el-card>
            <template #header><span>分析详情</span></template>
            <div class="analysis-text md-body" v-html="formatMarkdown(data.analysis)"></div>
          </el-card>
        </el-col>
        <el-col :span="10">
          <el-card>
            <template #header><span>改善建议</span></template>
            <div v-for="(s, i) in data.suggestions" :key="i" class="suggestion-item">
              <el-icon color="#409eff"><InfoFilled /></el-icon>
              <span>{{ s }}</span>
            </div>
          </el-card>
          <el-card style="margin-top: 16px" v-if="data.weather">
            <template #header><span>室外天气 ({{ data.weather.city }})</span></template>
            <el-descriptions :column="1" border size="small">
              <el-descriptions-item label="温度">{{ data.weather.temperature }}°C</el-descriptions-item>
              <el-descriptions-item label="湿度">{{ data.weather.humidity }}%</el-descriptions-item>
              <el-descriptions-item label="风速">{{ data.weather.windSpeed }} m/s</el-descriptions-item>
              <el-descriptions-item label="PM2.5">{{ data.weather.pm25 }} μg/m³</el-descriptions-item>
              <el-descriptions-item label="PM10">{{ data.weather.pm10 }} μg/m³</el-descriptions-item>
            </el-descriptions>
          </el-card>
        </el-col>
      </el-row>

      <el-card style="margin-top: 20px">
        <template #header><span>污染物对比图</span></template>
        <div ref="chartRef" style="height: 350px"></div>
      </el-card>

      <el-card style="margin-top: 20px" v-if="data.stats?.columnStats?.length">
        <template #header>
          <span>数据统计</span>
          <span style="margin-left: 12px; font-size: 12px; color: #909399">
            {{ data.stats.rowCount }} 行数据
            <template v-if="data.stats.timeRange">· {{ data.stats.timeRange.start }} ~ {{ data.stats.timeRange.end }}</template>
            <template v-if="data.stats.limitsStandard">· 限值标准：{{ data.stats.limitsStandard }}</template>
          </span>
        </template>
        <el-table :data="data.stats.columnStats" stripe size="small">
          <el-table-column label="指标" width="140">
            <template #default="{ row }">{{ row.label }}<span v-if="row.unit" style="color: #909399"> ({{ row.unit }})</span></template>
          </el-table-column>
          <el-table-column prop="count" label="有效值" width="80" />
          <el-table-column prop="mean" label="均值" />
          <el-table-column prop="min" label="最小" />
          <el-table-column prop="max" label="最大" />
          <el-table-column prop="p50" label="P50" />
          <el-table-column prop="p90" label="P90" />
          <el-table-column prop="p95" label="P95" />
          <el-table-column label="超标率" width="150">
            <template #default="{ row }">
              <template v-if="row.limit != null">
                <span :style="{ color: row.exceedRate > 0 ? '#f56c6c' : '#67c23a' }">{{ row.exceedRate }}%</span>
                <span style="color: #909399; font-size: 12px">（{{ row.exceededCount }} 条 / 限值 {{ row.limit }}）</span>
              </template>
              <template v-else>--</template>
            </template>
          </el-table-column>
        </el-table>
      </el-card>

      <el-card style="margin-top: 20px" v-if="data.dataFeedback">
        <template #header><span>数据反馈</span></template>
        <p>{{ data.dataFeedback }}</p>
      </el-card>
    </div>
  </div>
</template>

<script setup>
import { ref, onMounted, onUnmounted, nextTick } from 'vue'
import { useRoute } from 'vue-router'
import { InfoFilled } from '@element-plus/icons-vue'
import { getRecordDetail } from '../api/analysis'
import { formatMarkdown } from '../utils/markdown'
import { downloadMarkdown, printPageWithTitle } from '../utils/export'
import * as echarts from 'echarts'

const route = useRoute()
const loading = ref(false)
const data = ref(null)
const chartRef = ref(null)
let chartInstance = null

function handleBeforePrint() {
  chartInstance?.resize()
}

onMounted(async () => {
  const id = route.params.id
  if (!id) return
  loading.value = true
  try {
    const res = await getRecordDetail(id)
    data.value = { ...res.data.record, ...buildFromRecord(res.data) }
    await nextTick()
    renderChart()
    window.addEventListener('beforeprint', handleBeforePrint)
  } finally {
    loading.value = false
  }
})

onUnmounted(() => {
  window.removeEventListener('beforeprint', handleBeforePrint)
  chartInstance?.dispose()
  chartInstance = null
})

function handleExportMarkdown() {
  if (!data.value) return
  const d = data.value
  const riskMap = { low: '低风险', medium: '中风险', high: '高风险', very_high: '极高风险' }
  const reviewMap = { approved: '已通过专业复核', flagged: '专业复核提示（存在偏差）', pending: '待复核' }
  const lines = [
    `# 空气质量分析报告 #${d.recordId}`,
    '',
    `- 综合 AQI：${d.overallAqi ?? '--'}（${getAqiLevel(d.overallAqi)}）`,
    `- 室内 AQI：${d.indoorAqi ?? '--'}（${getAqiLevel(d.indoorAqi)}）`,
    `- 室外 AQI：${d.outdoorAqi ?? '--'}（${d.weather?.description || getAqiLevel(d.outdoorAqi)}）`,
    `- 健康风险等级：${riskMap[d.healthRiskLevel] || '--'}`,
    `- 复核状态：${reviewMap[d.reviewStatus] || '待复核'}`
  ]
  if (d.createdAt) lines.push(`- 分析时间：${String(d.createdAt).replace('T', ' ').slice(0, 19)}`)
  if (d.reviewNote) lines.push(`- 专业复核批注：${d.reviewNote}`)
  if (d.stats?.columnStats?.length) {
    lines.push('', '## 数据统计摘要', '', '| 指标 | 有效值 | 均值 | 最小 | 最大 | P95 | 超标率 |', '| --- | --- | --- | --- | --- | --- | --- |')
    for (const c of d.stats.columnStats) {
      const label = c.unit ? `${c.label} (${c.unit})` : c.label
      const exceed = c.limit != null ? `${c.exceedRate}%（${c.exceededCount} 条 / 限值 ${c.limit}）` : '--'
      lines.push(`| ${label} | ${c.count ?? '--'} | ${c.mean ?? '--'} | ${c.min ?? '--'} | ${c.max ?? '--'} | ${c.p95 ?? '--'} | ${exceed} |`)
    }
  }
  lines.push('', '## AI 分析详情', '', d.analysis || '')
  if (d.suggestions?.length) {
    lines.push('', '## 改善建议', '')
    d.suggestions.forEach((s, i) => lines.push(`${i + 1}. ${s}`))
  }
  if (d.dataFeedback) {
    lines.push('', '## 数据反馈', '', d.dataFeedback)
  }
  downloadMarkdown(`空气质量分析报告_${d.recordId}`, lines.join('\n'))
}

function handlePrint() {
  if (!data.value) return
  chartInstance?.resize()
  printPageWithTitle(`空气质量分析报告_${data.value.recordId}`)
}

function buildFromRecord(recordData) {
  const record = recordData.record
  // statsData/weatherData 为 JSON 字符串（后端 JSONB 列），老记录没有这些字段，判空后按原样渲染
  let stats = null
  if (record.statsData) {
    try { stats = JSON.parse(record.statsData) } catch { stats = null }
  }
  let weather = null
  if (record.weatherData) {
    try { weather = JSON.parse(record.weatherData) } catch { weather = null }
  }
  // 详情接口原样返回实体，aiSuggestions 是 JSON 字符串，需解析成数组（列表接口才已解析）
  let suggestions = record.aiSuggestions
  if (typeof suggestions === 'string') {
    try { suggestions = JSON.parse(suggestions) } catch { suggestions = [] }
  }
  return {
    recordId: record.id,
    overallAqi: record.overallAqi,
    indoorAqi: record.indoorAqi ?? null,
    outdoorAqi: record.outdoorAqi ?? null,
    healthRiskLevel: record.healthRiskLevel,
    analysis: record.aiAnalysis,
    suggestions: Array.isArray(suggestions) ? suggestions : [],
    dataFeedback: record.dataFeedback,
    weather,
    indoorData: recordData.indoorData || [],
    stats,
    legacy: !record.weatherData
  }
}

function getAqiColor(aqi) {
  if (aqi == null) return '#909399'
  if (aqi <= 50) return '#67c23a'
  if (aqi <= 100) return '#e6a23c'
  if (aqi <= 150) return '#f56c6c'
  return '#c45656'
}

function getAqiLevel(aqi) {
  if (aqi == null) return '--'
  if (aqi <= 50) return '优'
  if (aqi <= 100) return '良'
  if (aqi <= 150) return '轻度污染'
  if (aqi <= 200) return '中度污染'
  return '重度污染'
}

function renderChart() {
  if (!chartRef.value || !data.value) return
  chartInstance?.dispose()
  const chart = echarts.init(chartRef.value)
  chartInstance = chart
  const stats = data.value.stats
  const byField = stats ? Object.fromEntries((stats.columnStats || []).map(c => [c.field, c])) : null

  const categories = ['PM2.5', 'PM10', 'SO2', 'NO2', 'O3', 'CO']
  const fields = ['pm25', 'pm10', 'so2', 'no2', 'o3', 'co']
  if (byField?.formaldehyde) { categories.push('甲醛'); fields.push('formaldehyde') }
  if (byField?.tvoc) { categories.push('TVOC'); fields.push('tvoc') }

  // CO/甲醛/TVOC 单位为 mg/m³，×100 与其它 µg/m³ 指标同图可比（限值同步换算）
  const mgFields = new Set(['co', 'formaldehyde', 'tvoc'])
  // GB 3095-2012 二级(24h，O3 为 8h)：CO 4mg/m³×100=400；GB/T 18883：甲醛 0.08→8、TVOC 0.60→60
  const limits = [75, 150, 150, 80, 160, 400]
  if (byField?.formaldehyde) limits.push(8)
  if (byField?.tvoc) limits.push(60)

  let indoor
  if (byField) {
    // 统计值来自分析时持久化的 statsData，源文件删除后仍真实
    indoor = fields.map(f => {
      const c = byField[f]
      if (!c) return null
      return mgFields.has(f) ? +(c.mean * 100).toFixed(1) : +c.mean.toFixed(1)
    })
  } else {
    const list = data.value.indoorData || []
    const avg = (key, scale = 1) => {
      const vals = list.map(d => d[key]).filter(v => v != null)
      return vals.length ? +(vals.reduce((s, v) => s + v, 0) / vals.length * scale).toFixed(1) : null
    }
    indoor = [avg('pm25'), avg('pm10'), avg('so2'), avg('no2'), avg('o3'), avg('co', 100)]
  }
  // 天气快照只有 PM2.5/PM10，其余污染物室外无数据来源，置空而非编造
  const w = data.value.weather
  const outdoor = w ? [w.pm25, w.pm10, null, null, null, null] : [null, null, null, null, null, null]
  while (outdoor.length < categories.length) outdoor.push(null)

  chart.setOption({
    tooltip: { trigger: 'axis' },
    legend: { data: ['室内', '室外(天气)', '国标限值'] },
    xAxis: { type: 'category', data: categories },
    yAxis: { type: 'value', name: 'μg/m³' },
    series: [
      { name: '室内', type: 'bar', data: indoor, itemStyle: { color: '#409eff' } },
      { name: '室外(天气)', type: 'bar', data: outdoor, itemStyle: { color: '#67c23a' } },
      { name: '国标限值', type: 'line', data: limits, lineStyle: { color: '#f56c6c', type: 'dashed' }, itemStyle: { color: '#f56c6c' } }
    ]
  })
}
</script>

<style scoped>
.analysis-page { padding: 0; }
.stat-card { text-align: center; padding: 10px 0; }
.stat-label { font-size: 14px; color: #999; }
.stat-value { font-size: 36px; font-weight: bold; margin: 8px 0; }
.stat-desc { font-size: 13px; color: #666; }
.suggestion-item { display: flex; align-items: flex-start; gap: 8px; margin-bottom: 12px; font-size: 14px; line-height: 1.6; }
.analysis-text { font-size: 14px; line-height: 1.8; color: #333; }
</style>
