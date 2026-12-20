<template>
  <div v-loading="loading">
    <el-row :gutter="16">
      <el-col :span="6">
        <el-card shadow="hover" class="todo-card" @click="goReview('reports', 'pending')">
          <div class="stat-box">
            <div class="stat-num" style="color: #e6a23c">{{ overview.pendingReports || 0 }}</div>
            <div class="stat-label">待复核预警报告</div>
            <div class="stat-sub">已核验 {{ overview.approvedReports || 0 }} · 偏差 {{ overview.flaggedReports || 0 }}</div>
          </div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card shadow="hover" class="todo-card" @click="goReview('analyses', 'pending', true)">
          <div class="stat-box">
            <div class="stat-num" style="color: #f56c6c">{{ overview.pendingHighRiskAnalyses || 0 }}</div>
            <div class="stat-label">待复核高风险分析</div>
            <div class="stat-sub">全部待复核分析 {{ overview.pendingAnalyses || 0 }} 条</div>
          </div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card shadow="hover" class="todo-card" @click="router.push('/admin/knowledge')">
          <div class="stat-box">
            <div class="stat-num" :style="{ color: overview.failedKnowledge > 0 ? '#f56c6c' : '#67c23a' }">
              {{ overview.failedKnowledge || 0 }}
            </div>
            <div class="stat-label">解析失败知识文档</div>
            <div class="stat-sub">已上架 {{ overview.enabledKnowledge || 0 }} / 总计 {{ overview.totalKnowledge || 0 }} 篇</div>
          </div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card shadow="hover" class="todo-card" @click="router.push('/admin/review-logs')">
          <div class="stat-box">
            <div class="stat-num" style="color: #409eff">{{ overview.myReviewCount || 0 }}</div>
            <div class="stat-label">我的累计审核操作</div>
            <div class="stat-sub">累计已核验 {{ overview.approvedTotal || 0 }} · 偏差 {{ overview.flaggedTotal || 0 }}</div>
          </div>
        </el-card>
      </el-col>
    </el-row>

    <el-card style="margin-top: 20px">
      <template #header>
        <div class="card-header">
          <div class="header-left">
            <span>知识库检索质量与命中排行</span>
            <el-tag size="small" type="info">检索总计 {{ overview.totalRetrievalCount || 0 }} 次</el-tag>
            <el-tag size="small" :type="overview.zeroHitCount > 0 ? 'warning' : 'success'">
              零命中 {{ overview.zeroHitCount || 0 }} 次（命中率 {{ hitRateText }}）
            </el-tag>
          </div>
          <el-radio-group v-model="days" size="small" @change="loadOverview">
            <el-radio-button :value="7">近7天</el-radio-button>
            <el-radio-button :value="30">近30天</el-radio-button>
          </el-radio-group>
        </div>
      </template>

      <el-alert v-if="overview.zeroHitCount > 0" type="warning" show-icon :closable="false" style="margin-bottom: 16px"
        :title="`近 ${days} 天共有 ${overview.zeroHitCount} 次问答未命中知识库，建议在「知识库质检」中使用 RAG 召回测试排查并补充相关标准文档。`" />

      <el-row :gutter="20">
        <el-col :span="12">
          <div class="sub-title">每日检索趋势</div>
          <BaseChart :option="retrievalOption" height="300px" />
        </el-col>
        <el-col :span="12">
          <div class="sub-title">高频命中文档排行（Top 10）</div>
          <BaseChart v-if="(overview.retrievalRanking || []).length" :option="rankingOption" height="300px" />
          <el-empty v-else description="暂无检索命中数据" :image-size="80" />
        </el-col>
      </el-row>
    </el-card>

    <el-card style="margin-top: 20px">
      <template #header><span>快捷入口</span></template>
      <div class="quick-actions">
        <el-button type="primary" @click="router.push({ path: '/admin/knowledge', query: { searchTest: '1' } })">
          打开 RAG 召回测试
        </el-button>
        <el-button type="warning" plain @click="goReview('reports', 'pending')">
          处理待复核预警报告
        </el-button>
        <el-button type="danger" plain @click="goReview('analyses', 'pending', true)">
          复核高风险分析记录
        </el-button>
        <el-button plain @click="router.push('/admin/review-logs')">
          查看审核操作日志
        </el-button>
      </div>
    </el-card>
  </div>
</template>

<script setup>
import { ref, computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { getReviewOverview } from '../../api/review'
import BaseChart from '../../components/BaseChart.vue'

const router = useRouter()
const loading = ref(false)
const days = ref(30)
const overview = ref({})

const hitRateText = computed(() => {
  const total = overview.value.totalRetrievalCount || 0
  if (!total) return '--'
  const zero = overview.value.zeroHitCount || 0
  return `${(((total - zero) / total) * 100).toFixed(1)}%`
})

const retrievalOption = computed(() => {
  const arr = overview.value.retrievalTrend || []
  return {
    tooltip: { trigger: 'axis' },
    grid: { left: 45, right: 20, top: 20, bottom: 30 },
    xAxis: { type: 'category', data: arr.map(d => d.date.slice(5)) },
    yAxis: { type: 'value', minInterval: 1 },
    series: [{
      name: '检索次数',
      type: 'line',
      smooth: true,
      data: arr.map(d => d.count),
      itemStyle: { color: '#67c23a' },
      areaStyle: { opacity: 0.2 }
    }]
  }
})

const rankingOption = computed(() => {
  const r = [...(overview.value.retrievalRanking || [])].reverse()
  return {
    tooltip: { trigger: 'axis', axisPointer: { type: 'shadow' } },
    grid: { left: 140, right: 30, top: 20, bottom: 30 },
    xAxis: { type: 'value', minInterval: 1 },
    yAxis: {
      type: 'category',
      data: r.map(x => x.title?.length > 14 ? `${x.title.slice(0, 14)}…` : x.title)
    },
    series: [{ name: '命中次数', type: 'bar', data: r.map(x => x.count), itemStyle: { color: '#409eff' } }]
  }
})

async function loadOverview() {
  loading.value = true
  try {
    const res = await getReviewOverview(days.value)
    overview.value = res.data || {}
  } finally {
    loading.value = false
  }
}

function goReview(tab, status, highRisk = false) {
  const query = { tab, status }
  if (highRisk) query.highRisk = '1'
  router.push({ path: '/admin/review-content', query })
}

onMounted(() => { loadOverview() })
</script>

<style scoped>
.todo-card { cursor: pointer; transition: transform 0.15s ease; }
.todo-card:hover { transform: translateY(-2px); }
.stat-box { text-align: center; padding: 6px 0; }
.stat-num { font-size: 32px; font-weight: bold; }
.stat-label { color: #303133; font-size: 14px; font-weight: 500; margin-top: 6px; }
.stat-sub { color: #909399; font-size: 12px; margin-top: 6px; }
.card-header { display: flex; justify-content: space-between; align-items: center; flex-wrap: wrap; gap: 10px; }
.header-left { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.sub-title { font-size: 13px; color: #606266; margin-bottom: 8px; }
.quick-actions { display: flex; gap: 12px; flex-wrap: wrap; }
</style>
