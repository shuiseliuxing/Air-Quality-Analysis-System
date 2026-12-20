<template>
  <el-card>
    <template #header>
      <div class="header-bar">
        <span>AI 报告与分析复核</span>
        <span class="header-tip">核验 AI 输出的数值引用、国标判定与健康建议是否准确，复核结论会同步展示给用户</span>
      </div>
    </template>

    <el-tabs v-model="activeTab" @tab-change="onTabChange">
      <!-- 预警报告复核 -->
      <el-tab-pane label="融合预警报告复核" name="reports">
        <div class="filter-bar">
          <el-input v-model="reportFilter.keyword" placeholder="搜索报告标题/用户名/城市" clearable style="width: 220px" @keyup.enter="searchReports" @clear="searchReports" />
          <el-select v-model="reportFilter.reviewStatus" placeholder="复核状态" clearable style="width: 135px" @change="searchReports">
            <el-option label="待复核" value="pending" />
            <el-option label="已核验无误" value="approved" />
            <el-option label="存在偏差" value="flagged" />
          </el-select>
          <el-select v-model="reportFilter.triggerSource" placeholder="触发方式" clearable style="width: 120px" @change="searchReports">
            <el-option label="手动" value="manual" />
            <el-option label="登录" value="login" />
            <el-option label="定时" value="auto" />
            <el-option label="订阅" value="subscribe" />
          </el-select>
          <el-button type="primary" plain @click="searchReports">查询</el-button>
        </div>

        <el-table :data="reportList" v-loading="reportLoading" stripe>
          <el-table-column prop="id" label="ID" width="70" />
          <el-table-column prop="title" label="报告标题" min-width="220" show-overflow-tooltip />
          <el-table-column label="用户 / 城市" width="160">
            <template #default="{ row }">
              <span>{{ row.username }}</span>
              <span v-if="row.city" class="sub-text"> · {{ row.city }}</span>
            </template>
          </el-table-column>
          <el-table-column label="触发方式" width="90">
            <template #default="{ row }">
              <el-tag size="small" :type="sourceTag(row.triggerSource)">{{ sourceText(row.triggerSource) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="复核状态" width="115">
            <template #default="{ row }">
              <el-tag size="small" :type="reviewTag(row.reviewStatus)">{{ reviewText(row.reviewStatus) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="reviewNote" label="复核批注" min-width="180" show-overflow-tooltip>
            <template #default="{ row }">{{ row.reviewNote || '--' }}</template>
          </el-table-column>
          <el-table-column label="生成时间" width="165">
            <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="100" fixed="right">
            <template #default="{ row }">
              <el-button type="primary" link @click="openReportDrawer(row)">复核查看</el-button>
            </template>
          </el-table-column>
        </el-table>

        <div class="pager">
          <el-pagination v-model:current-page="reportPage" :page-size="10" :total="reportTotal" layout="total, prev, pager, next" @current-change="loadReports" />
        </div>
      </el-tab-pane>

      <!-- 数据分析复核 -->
      <el-tab-pane label="数据分析记录复核" name="analyses">
        <div class="filter-bar">
          <el-input v-model="analysisFilter.keyword" placeholder="搜索用户名/城市" clearable style="width: 200px" @keyup.enter="searchAnalyses" @clear="searchAnalyses" />
          <el-select v-model="analysisFilter.reviewStatus" placeholder="复核状态" clearable style="width: 135px" @change="searchAnalyses">
            <el-option label="待复核" value="pending" />
            <el-option label="已核验无误" value="approved" />
            <el-option label="存在偏差" value="flagged" />
          </el-select>
          <el-select v-model="analysisFilter.riskLevel" placeholder="风险等级" clearable style="width: 125px" :disabled="analysisFilter.highRiskOnly" @change="searchAnalyses">
            <el-option label="低风险" value="low" />
            <el-option label="中风险" value="medium" />
            <el-option label="高风险" value="high" />
            <el-option label="极高风险" value="very_high" />
          </el-select>
          <el-checkbox v-model="analysisFilter.highRiskOnly" @change="searchAnalyses">仅看高/极高风险</el-checkbox>
          <el-button type="primary" plain @click="searchAnalyses">查询</el-button>
        </div>

        <el-table :data="analysisList" v-loading="analysisLoading" stripe>
          <el-table-column prop="id" label="ID" width="70" />
          <el-table-column label="用户 / 城市" width="160">
            <template #default="{ row }">
              <span>{{ row.username }}</span>
              <span v-if="row.city" class="sub-text"> · {{ row.city }}</span>
            </template>
          </el-table-column>
          <el-table-column label="综合 / 室内 / 室外 AQI" width="180">
            <template #default="{ row }">
              <strong>{{ row.overallAqi ?? '--' }}</strong>
              <span class="sub-text"> / {{ row.indoorAqi ?? '--' }} / {{ row.outdoorAqi ?? '--' }}</span>
            </template>
          </el-table-column>
          <el-table-column label="健康风险" width="100">
            <template #default="{ row }">
              <el-tag size="small" :type="riskTag(row.healthRiskLevel)">{{ riskText(row.healthRiskLevel) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column label="复核状态" width="115">
            <template #default="{ row }">
              <el-tag size="small" :type="reviewTag(row.reviewStatus)">{{ reviewText(row.reviewStatus) }}</el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="reviewNote" label="复核批注" min-width="180" show-overflow-tooltip>
            <template #default="{ row }">{{ row.reviewNote || '--' }}</template>
          </el-table-column>
          <el-table-column label="分析时间" width="165">
            <template #default="{ row }">{{ formatTime(row.createdAt) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="100" fixed="right">
            <template #default="{ row }">
              <el-button type="primary" link @click="openAnalysisDrawer(row)">复核查看</el-button>
            </template>
          </el-table-column>
        </el-table>

        <div class="pager">
          <el-pagination v-model:current-page="analysisPage" :page-size="10" :total="analysisTotal" layout="total, prev, pager, next" @current-change="loadAnalyses" />
        </div>
      </el-tab-pane>
    </el-tabs>

    <!-- 复核抽屉（兼容预警报告与数据分析） -->
    <el-drawer v-model="drawerVisible" :title="drawerTitle" size="82%" destroy-on-close>
      <div v-loading="detailLoading" class="review-layout">
        <!-- 左侧：原文与原始数据对照区 -->
        <div class="content-pane">
          <div v-if="detailProfile && detailProfile.username" class="profile-box">
            <span class="profile-title">用户画像参考：</span>
            <el-tag size="small" type="info">{{ detailProfile.username }}</el-tag>
            <el-tag v-if="detailProfile.city" size="small">城市：{{ detailProfile.city }}</el-tag>
            <el-tag v-if="detailProfile.environmentType" size="small">环境：{{ detailProfile.environmentType }}</el-tag>
            <el-tag v-if="detailProfile.roomArea" size="small">面积：{{ detailProfile.roomArea }}㎡</el-tag>
            <el-tag v-if="detailProfile.ventilation" size="small">通风：{{ ventilationText(detailProfile.ventilation) }}</el-tag>
            <el-tag v-if="formatList(detailProfile.sensitivePeople)" size="small" type="warning">
              敏感人群：{{ formatList(detailProfile.sensitivePeople) }}
            </el-tag>
            <el-tag v-if="formatList(detailProfile.healthFocus)" size="small" type="success">
              关注点：{{ formatList(detailProfile.healthFocus) }}
            </el-tag>
          </div>

          <!-- 预警报告内容 -->
          <template v-if="drawerType === 'report' && reportDetail">
            <el-card shadow="never" style="margin-top: 12px">
              <div class="md-body" v-html="formatMarkdown(reportDetail.content)"></div>
            </el-card>
          </template>

          <!-- 数据分析内容（原始统计表 + AI 正文对照） -->
          <template v-if="drawerType === 'analysis' && analysisDetail">
            <el-row :gutter="12" style="margin-top: 12px">
              <el-col :span="6">
                <el-card shadow="never"><div class="mini-stat"><div class="k">综合 AQI</div><div class="v">{{ analysisDetail.overallAqi ?? '--' }}</div></div></el-card>
              </el-col>
              <el-col :span="6">
                <el-card shadow="never"><div class="mini-stat"><div class="k">室内 AQI</div><div class="v">{{ analysisDetail.indoorAqi ?? '--' }}</div></div></el-card>
              </el-col>
              <el-col :span="6">
                <el-card shadow="never"><div class="mini-stat"><div class="k">室外 AQI</div><div class="v">{{ analysisDetail.outdoorAqi ?? '--' }}</div></div></el-card>
              </el-col>
              <el-col :span="6">
                <el-card shadow="never">
                  <div class="mini-stat">
                    <div class="k">健康风险</div>
                    <div style="margin-top: 6px">
                      <el-tag :type="riskTag(analysisDetail.healthRiskLevel)">{{ riskText(analysisDetail.healthRiskLevel) }}</el-tag>
                    </div>
                  </div>
                </el-card>
              </el-col>
            </el-row>

            <el-card v-if="parsedStats?.columnStats?.length" shadow="never" style="margin-top: 12px">
              <template #header><span>原始监测统计核对（{{ parsedStats.rowCount }} 行）</span></template>
              <el-table :data="parsedStats.columnStats" size="small" stripe>
                <el-table-column label="指标" width="130">
                  <template #default="{ row }">{{ row.label }}<span v-if="row.unit" class="sub-text"> ({{ row.unit }})</span></template>
                </el-table-column>
                <el-table-column prop="mean" label="均值" width="80" />
                <el-table-column prop="max" label="最大" width="80" />
                <el-table-column prop="p95" label="P95" width="80" />
                <el-table-column label="超标率">
                  <template #default="{ row }">
                    <template v-if="row.limit != null">
                      <span :style="{ color: row.exceedRate > 0 ? '#f56c6c' : '#67c23a', fontWeight: 600 }">{{ row.exceedRate }}%</span>
                      <span class="sub-text">（超标 {{ row.exceededCount }} 条 / 限值 {{ row.limit }}）</span>
                    </template>
                    <template v-else>--</template>
                  </template>
                </el-table-column>
              </el-table>
            </el-card>

            <el-card shadow="never" style="margin-top: 12px">
              <template #header><span>AI 分析正文</span></template>
              <div class="md-body" v-html="formatMarkdown(analysisDetail.aiAnalysis)"></div>
            </el-card>

            <el-card v-if="parsedSuggestions.length" shadow="never" style="margin-top: 12px">
              <template #header><span>AI 改善建议</span></template>
              <ul class="suggestion-list">
                <li v-for="(s, i) in parsedSuggestions" :key="i">{{ s }}</li>
              </ul>
            </el-card>
          </template>
        </div>

        <!-- 右侧：审核操作面板 -->
        <div class="action-pane">
          <el-card shadow="never">
            <template #header><span>专业复核结论</span></template>
            <div v-if="detailReviewerName" class="last-review">
              最近复核：{{ detailReviewerName }}（{{ formatTime(detailReviewedAt) }}）
            </div>
            <el-form label-position="top">
              <el-form-item label="复核判定">
                <el-radio-group v-model="reviewForm.reviewStatus">
                  <el-radio-button value="approved">已核验无误</el-radio-button>
                  <el-radio-button value="flagged">存在偏差</el-radio-button>
                  <el-radio-button value="pending">重置待复核</el-radio-button>
                </el-radio-group>
              </el-form-item>

              <el-form-item label="快捷批注模板">
                <div class="quick-notes">
                  <el-tag v-for="tpl in QUICK_NOTES" :key="tpl" size="small" effect="plain" class="tpl-tag" @click="appendNote(tpl)">
                    {{ tpl }}
                  </el-tag>
                </div>
              </el-form-item>

              <el-form-item :label="reviewForm.reviewStatus === 'flagged' ? '复核批注（必填，将提示给用户）' : '复核批注 / 专家补充建议（可选）'">
                <el-input
                  v-model="reviewForm.reviewNote"
                  type="textarea"
                  :rows="6"
                  maxlength="500"
                  show-word-limit
                  placeholder="填写数值核对结果、国标纠偏或专家补充防护建议"
                />
              </el-form-item>

              <el-button type="primary" style="width: 100%" :loading="submitting" @click="handleSubmitReview">
                保存复核结论
              </el-button>
            </el-form>
          </el-card>
        </div>
      </div>
    </el-drawer>
  </el-card>
</template>

<script setup>
import { ref, reactive, computed, onMounted } from 'vue'
import { useRoute } from 'vue-router'
import { ElMessage } from 'element-plus'
import {
  getReviewReports,
  getReviewReportDetail,
  submitReportReview,
  getReviewAnalyses,
  getReviewAnalysisDetail,
  submitAnalysisReview
} from '../../api/review'
import { formatMarkdown } from '../../utils/markdown'

const QUICK_NOTES = [
  '已核对监测统计与国标限值，结论准确。',
  '数值引用与原始统计存在轻微偏差，请以统计表为准。',
  '国标限值引用不准确，需结合最新 GB/T 18883-2022 复核。',
  '建议补充针对敏感人群的室内通风与净化器使用提示。'
]

const route = useRoute()
const activeTab = ref('reports')

const reportList = ref([])
const reportLoading = ref(false)
const reportPage = ref(1)
const reportTotal = ref(0)
const reportFilter = reactive({ keyword: '', reviewStatus: '', triggerSource: '' })

const analysisList = ref([])
const analysisLoading = ref(false)
const analysisPage = ref(1)
const analysisTotal = ref(0)
const analysisFilter = reactive({ keyword: '', reviewStatus: '', riskLevel: '', highRiskOnly: false })

const drawerVisible = ref(false)
const drawerType = ref('report')
const detailLoading = ref(false)
const submitting = ref(false)
const currentId = ref(null)
const reportDetail = ref(null)
const analysisDetail = ref(null)
const detailProfile = ref(null)
const detailReviewerName = ref('')
const detailReviewedAt = ref('')
const reviewForm = reactive({ reviewStatus: 'approved', reviewNote: '' })

const drawerTitle = computed(() => {
  if (drawerType.value === 'report') {
    return `预警报告复核 #${currentId.value || ''} ${reportDetail.value?.title ? '- ' + reportDetail.value.title : ''}`
  }
  return `数据分析记录复核 #${currentId.value || ''}`
})

const parsedStats = computed(() => {
  const raw = analysisDetail.value?.statsData
  if (!raw) return null
  if (typeof raw === 'object') return raw
  try { return JSON.parse(raw) } catch { return null }
})

const parsedSuggestions = computed(() => {
  const raw = analysisDetail.value?.aiSuggestions
  if (!raw) return []
  if (Array.isArray(raw)) return raw
  try {
    const parsed = JSON.parse(raw)
    return Array.isArray(parsed) ? parsed : []
  } catch { return [] }
})

function formatTime(t) { return t ? t.replace('T', ' ').slice(0, 19) : '' }
function sourceText(s) { return { manual: '手动', login: '登录', auto: '定时', subscribe: '订阅' }[s] || s }
function sourceTag(s) { return { manual: 'primary', login: 'success', auto: 'warning', subscribe: 'success' }[s] || 'info' }
function reviewText(s) { return { pending: '待复核', approved: '已核验无误', flagged: '存在偏差' }[s] || '待复核' }
function reviewTag(s) { return { pending: 'info', approved: 'success', flagged: 'danger' }[s] || 'info' }
function riskText(r) { return { low: '低风险', medium: '中风险', high: '高风险', very_high: '极高风险' }[r] || '--' }
function riskTag(r) { return { low: 'success', medium: 'warning', high: 'danger', very_high: 'danger' }[r] || 'info' }
function ventilationText(v) { return { good: '良好', medium: '一般', poor: '较差' }[v] || v }

function formatList(val) {
  if (!val) return ''
  if (Array.isArray(val)) return val.join('、')
  if (typeof val === 'string') {
    try {
      const arr = JSON.parse(val)
      return Array.isArray(arr) ? arr.join('、') : val
    } catch { return val }
  }
  return ''
}

function appendNote(tpl) {
  reviewForm.reviewNote = reviewForm.reviewNote ? `${reviewForm.reviewNote}\n${tpl}` : tpl
}

async function loadReports() {
  reportLoading.value = true
  try {
    const res = await getReviewReports({
      page: reportPage.value,
      size: 10,
      keyword: reportFilter.keyword.trim() || undefined,
      reviewStatus: reportFilter.reviewStatus || undefined,
      triggerSource: reportFilter.triggerSource || undefined
    })
    reportList.value = res.data.list || []
    reportTotal.value = res.data.total || 0
  } finally {
    reportLoading.value = false
  }
}

function searchReports() {
  reportPage.value = 1
  loadReports()
}

async function loadAnalyses() {
  analysisLoading.value = true
  try {
    const res = await getReviewAnalyses({
      page: analysisPage.value,
      size: 10,
      keyword: analysisFilter.keyword.trim() || undefined,
      reviewStatus: analysisFilter.reviewStatus || undefined,
      riskLevel: analysisFilter.highRiskOnly ? undefined : (analysisFilter.riskLevel || undefined),
      highRiskOnly: analysisFilter.highRiskOnly || undefined
    })
    analysisList.value = res.data.list || []
    analysisTotal.value = res.data.total || 0
  } finally {
    analysisLoading.value = false
  }
}

function searchAnalyses() {
  analysisPage.value = 1
  loadAnalyses()
}

function onTabChange(tab) {
  if (tab === 'reports' && !reportList.value.length) loadReports()
  if (tab === 'analyses' && !analysisList.value.length) loadAnalyses()
}

async function openReportDrawer(row) {
  drawerType.value = 'report'
  currentId.value = row.id
  reportDetail.value = null
  analysisDetail.value = null
  detailProfile.value = null
  drawerVisible.value = true
  detailLoading.value = true
  try {
    const res = await getReviewReportDetail(row.id)
    reportDetail.value = res.data.report
    detailProfile.value = res.data.userProfile
    detailReviewerName.value = res.data.reviewerName || ''
    detailReviewedAt.value = res.data.report?.reviewedAt || ''
    reviewForm.reviewStatus = res.data.report?.reviewStatus === 'pending' ? 'approved' : (res.data.report?.reviewStatus || 'approved')
    reviewForm.reviewNote = res.data.report?.reviewNote || ''
  } finally {
    detailLoading.value = false
  }
}

async function openAnalysisDrawer(row) {
  drawerType.value = 'analysis'
  currentId.value = row.id
  reportDetail.value = null
  analysisDetail.value = null
  detailProfile.value = null
  drawerVisible.value = true
  detailLoading.value = true
  try {
    const res = await getReviewAnalysisDetail(row.id)
    analysisDetail.value = res.data.record
    detailProfile.value = res.data.userProfile
    detailReviewerName.value = res.data.reviewerName || ''
    detailReviewedAt.value = res.data.record?.reviewedAt || ''
    reviewForm.reviewStatus = res.data.record?.reviewStatus === 'pending' ? 'approved' : (res.data.record?.reviewStatus || 'approved')
    reviewForm.reviewNote = res.data.record?.reviewNote || ''
  } finally {
    detailLoading.value = false
  }
}

async function handleSubmitReview() {
  if (reviewForm.reviewStatus === 'flagged' && !reviewForm.reviewNote.trim()) {
    ElMessage.warning('标记为「存在偏差」时请填写复核批注说明原因')
    return
  }
  submitting.value = true
  try {
    const payload = {
      reviewStatus: reviewForm.reviewStatus,
      reviewNote: reviewForm.reviewNote.trim()
    }
    if (drawerType.value === 'report') {
      await submitReportReview(currentId.value, payload)
      ElMessage.success('预警报告复核结论已保存')
      drawerVisible.value = false
      loadReports()
    } else {
      await submitAnalysisReview(currentId.value, payload)
      ElMessage.success('分析记录复核结论已保存')
      drawerVisible.value = false
      loadAnalyses()
    }
  } finally {
    submitting.value = false
  }
}

onMounted(() => {
  if (route.query.tab === 'analyses') {
    activeTab.value = 'analyses'
    if (route.query.status) analysisFilter.reviewStatus = String(route.query.status)
    if (route.query.highRisk === '1') analysisFilter.highRiskOnly = true
    loadAnalyses()
  } else {
    if (route.query.status) reportFilter.reviewStatus = String(route.query.status)
    loadReports()
  }
})
</script>

<style scoped>
.header-bar { display: flex; justify-content: space-between; align-items: center; flex-wrap: wrap; gap: 8px; }
.header-tip { font-size: 12px; color: #909399; }
.filter-bar { display: flex; gap: 10px; align-items: center; flex-wrap: wrap; margin-bottom: 14px; }
.sub-text { font-size: 12px; color: #909399; }
.pager { margin-top: 16px; display: flex; justify-content: flex-end; }
.review-layout { display: flex; gap: 18px; align-items: flex-start; }
.content-pane { flex: 1; min-width: 0; }
.action-pane { width: 340px; flex-shrink: 0; position: sticky; top: 0; }
.profile-box { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; padding: 10px 12px; background: #f5f7fa; border-radius: 6px; }
.profile-title { font-size: 13px; font-weight: 500; color: #606266; }
.mini-stat { text-align: center; }
.mini-stat .k { font-size: 12px; color: #909399; }
.mini-stat .v { font-size: 24px; font-weight: bold; margin-top: 4px; color: #303133; }
.suggestion-list { margin: 0; padding-left: 18px; line-height: 1.8; font-size: 14px; }
.last-review { font-size: 12px; color: #909399; margin-bottom: 12px; }
.quick-notes { display: flex; flex-wrap: wrap; gap: 6px; }
.tpl-tag { cursor: pointer; white-space: normal; height: auto; padding: 4px 8px; line-height: 1.4; }
</style>
