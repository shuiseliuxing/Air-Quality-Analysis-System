<template>
  <div v-loading="loading">
    <el-card shadow="never">
      <template #header><span>账号信息</span></template>
      <el-descriptions :column="2" border>
        <el-descriptions-item label="用户名">{{ username }}</el-descriptions-item>
        <el-descriptions-item label="角色"><el-tag>{{ role }}</el-tag></el-descriptions-item>
        <el-descriptions-item label="当前城市">
          {{ cityLabel(city) || '未设置' }}
          <el-button link type="primary" size="small" @click="showCityDialog = true">
            {{ city ? '修改' : '设置' }}
          </el-button>
        </el-descriptions-item>
      </el-descriptions>
    </el-card>

    <el-row :gutter="20" style="margin-top: 16px">
      <el-col :span="8">
        <el-card shadow="hover">
          <div class="stat-card">
            <div class="stat-label">历史分析次数</div>
            <div class="stat-value">{{ analysisCount }}</div>
            <div class="stat-desc">累计数据分析</div>
          </div>
        </el-card>
      </el-col>
      <el-col :span="8">
        <el-card shadow="hover">
          <div class="stat-card">
            <div class="stat-label">最后登录</div>
            <div class="stat-value stat-date">{{ formatDate(lastLoginAt) }}</div>
            <div class="stat-desc">上次登录时间</div>
          </div>
        </el-card>
      </el-col>
      <el-col :span="8">
        <el-card shadow="hover">
          <div class="stat-card">
            <div class="stat-label">注册时间</div>
            <div class="stat-value stat-date">{{ formatDate(createdAt) }}</div>
            <div class="stat-desc">账号创建时间</div>
          </div>
        </el-card>
      </el-col>
    </el-row>

    <el-card shadow="never" style="margin-top: 16px">
      <template #header>
        <div class="memory-header">
          <span>健康与居住画像</span>
          <span class="memory-tip">用于智能对话、数据分析与融合预警报告的个性化建议生成</span>
        </div>
      </template>
      <el-form :model="profileForm" label-width="92px">
        <el-row :gutter="20">
          <el-col :span="8">
            <el-form-item label="环境类型">
              <el-select v-model="profileForm.environmentType" placeholder="请选择或输入" clearable filterable allow-create default-first-option style="width: 100%">
                <el-option v-for="item in ENV_OPTIONS" :key="item" :label="item" :value="item" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="房间面积">
              <el-input-number v-model="profileForm.roomArea" :min="1" :max="10000" :precision="1" :step="5" controls-position="right" placeholder="㎡" style="width: 100%" />
            </el-form-item>
          </el-col>
          <el-col :span="8">
            <el-form-item label="通风条件">
              <el-radio-group v-model="profileForm.ventilation">
                <el-radio-button value="good">良好</el-radio-button>
                <el-radio-button value="medium">一般</el-radio-button>
                <el-radio-button value="poor">较差</el-radio-button>
              </el-radio-group>
            </el-form-item>
          </el-col>
        </el-row>
        <el-row :gutter="20">
          <el-col :span="12">
            <el-form-item label="敏感人群">
              <el-select v-model="profileForm.sensitivePeople" multiple filterable allow-create default-first-option collapse-tags-tooltip placeholder="可多选或输入自定义人群" style="width: 100%">
                <el-option v-for="item in SENSITIVE_OPTIONS" :key="item" :label="item" :value="item" />
              </el-select>
            </el-form-item>
          </el-col>
          <el-col :span="12">
            <el-form-item label="健康关注点">
              <el-select v-model="profileForm.healthFocus" multiple filterable allow-create default-first-option collapse-tags-tooltip placeholder="可多选或输入关注指标" style="width: 100%">
                <el-option v-for="item in FOCUS_OPTIONS" :key="item" :label="item" :value="item" />
              </el-select>
            </el-form-item>
          </el-col>
        </el-row>
        <div style="text-align: right">
          <el-button type="primary" :loading="savingProfile" @click="handleSaveProfile">保存画像</el-button>
        </div>
      </el-form>
    </el-card>

    <el-card shadow="never" style="margin-top: 16px">
      <template #header>
        <div class="memory-header">
          <span>用户记忆</span>
          <span class="memory-tip">AI 会在对话与分析中自动记录你的特征（如敏感人群、健康关注点），你也可以手动编辑</span>
        </div>
      </template>
      <el-input
        v-model="memory"
        type="textarea"
        :autosize="{ minRows: 4, maxRows: 10 }"
        maxlength="800"
        show-word-limit
        placeholder="暂无记忆。与 AI 对话或进行数据分析后，系统会自动记录你的相关特征；你也可以在此手动补充。"
      />
      <div style="margin-top: 12px; text-align: right">
        <el-button type="primary" :loading="saving" @click="handleSaveMemory">保存记忆</el-button>
      </div>
    </el-card>

    <el-card shadow="never" style="margin-top: 16px">
      <template #header><span>修改密码</span></template>
      <div class="setting-row">
        <span class="danger-tip">修改密码需验证原密码，修改成功后需使用新密码重新登录。</span>
        <el-button type="primary" @click="pwdDialogVisible = true">修改密码</el-button>
      </div>
    </el-card>

    <el-card shadow="never" style="margin-top: 16px">
      <template #header><span>账户注销</span></template>
      <div class="danger-zone">
        <span class="danger-tip">注销后，您的对话、上传文件、监测数据、分析记录与预警报告将全部永久删除，且不可恢复。</span>
        <el-button type="danger" :loading="deleting" @click="handleDeleteAccount">注销账户</el-button>
      </div>
    </el-card>

    <CityDialog v-model="showCityDialog" :city="city" @saved="c => city = c" @located="c => city = c" />

    <el-dialog v-model="pwdDialogVisible" title="修改密码" width="420px" @closed="resetPwdForm">
      <el-form ref="pwdFormRef" :model="pwdForm" :rules="pwdRules" label-width="100px">
        <el-form-item label="原密码" prop="oldPassword">
          <el-input v-model="pwdForm.oldPassword" type="password" show-password placeholder="请输入原密码" />
        </el-form-item>
        <el-form-item label="新密码" prop="newPassword">
          <el-input v-model="pwdForm.newPassword" type="password" show-password placeholder="6-30 位字符" />
        </el-form-item>
        <el-form-item label="确认新密码" prop="confirmPassword">
          <el-input v-model="pwdForm.confirmPassword" type="password" show-password placeholder="请再次输入新密码" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="pwdDialogVisible = false">取消</el-button>
        <el-button type="primary" :loading="pwdSubmitting" @click="handleChangePassword">确认修改</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, reactive, onMounted } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { useRouter } from 'vue-router'
import { getProfile, updateProfile, updateMemory, deleteAccount, changePassword } from '../api/auth'
import { useUserStore } from '../stores/user'
import { cityLabel } from '../utils/city'
import CityDialog from '../components/CityDialog.vue'

const userStore = useUserStore()
const router = useRouter()
const roleLabel = (r) => (r === 'ADMIN' ? '管理员' : r === 'REVIEWER' ? '审核员' : '普通用户')

const ENV_OPTIONS = ['住宅卧室', '住宅客厅', '新装修房屋', '母婴房', '办公室', '教室', '其他']
const SENSITIVE_OPTIONS = ['老人', '儿童', '孕妇', '哮喘患者', '过敏性鼻炎', '心血管疾病', '宠物']
const FOCUS_OPTIONS = ['甲醛防控', 'TVOC异味', 'PM2.5防护', '臭氧防护', '温湿度舒适度', '开窗通风时机', '睡眠空气质量']

const loading = ref(false)
const savingProfile = ref(false)
const saving = ref(false)
const deleting = ref(false)
const profileForm = reactive({
  environmentType: '',
  roomArea: null,
  ventilation: '',
  sensitivePeople: [],
  healthFocus: []
})
const username = ref(userStore.username || '')
const role = ref(roleLabel(userStore.role))
const memory = ref('')
const city = ref('')
const showCityDialog = ref(false)
const analysisCount = ref(0)
const lastLoginAt = ref(null)
const createdAt = ref(null)

const pwdDialogVisible = ref(false)
const pwdSubmitting = ref(false)
const pwdFormRef = ref(null)
const pwdForm = reactive({ oldPassword: '', newPassword: '', confirmPassword: '' })
const pwdRules = {
  oldPassword: [{ required: true, message: '请输入原密码', trigger: 'blur' }],
  newPassword: [
    { required: true, message: '请输入新密码', trigger: 'blur' },
    { min: 6, max: 30, message: '新密码长度必须在6-30个字符之间', trigger: 'blur' }
  ],
  confirmPassword: [
    { required: true, message: '请再次输入新密码', trigger: 'blur' },
    {
      validator: (rule, value, callback) => {
        if (value !== pwdForm.newPassword) callback(new Error('两次输入的新密码不一致'))
        else callback()
      },
      trigger: 'blur'
    }
  ]
}

function formatDate(value) {
  if (!value) return '—'
  const d = new Date(value)
  return isNaN(d.getTime()) ? '—' : d.toLocaleString('zh-CN')
}

onMounted(async () => {
  loading.value = true
  try {
    const res = await getProfile()
    const d = res.data || {}
    if (d.username) username.value = d.username
    if (d.role) role.value = roleLabel(d.role)
    memory.value = d.memory || ''
    city.value = d.city || ''
    profileForm.environmentType = d.environmentType || ''
    profileForm.roomArea = d.roomArea != null ? Number(d.roomArea) : null
    profileForm.ventilation = d.ventilation || ''
    profileForm.sensitivePeople = Array.isArray(d.sensitivePeople) ? [...d.sensitivePeople] : []
    profileForm.healthFocus = Array.isArray(d.healthFocus) ? [...d.healthFocus] : []
    analysisCount.value = d.analysisCount ?? 0
    lastLoginAt.value = d.lastLoginAt
    createdAt.value = d.createdAt
  } finally {
    loading.value = false
  }
})

async function handleSaveProfile() {
  savingProfile.value = true
  try {
    await updateProfile({
      environmentType: profileForm.environmentType || null,
      roomArea: profileForm.roomArea != null && profileForm.roomArea !== '' ? Number(profileForm.roomArea) : null,
      ventilation: profileForm.ventilation || null,
      sensitivePeople: profileForm.sensitivePeople,
      healthFocus: profileForm.healthFocus
    })
    ElMessage.success('健康与居住画像已保存')
  } finally {
    savingProfile.value = false
  }
}

async function handleSaveMemory() {
  saving.value = true
  try {
    await updateMemory(memory.value)
    ElMessage.success('记忆已保存')
  } finally {
    saving.value = false
  }
}

function resetPwdForm() {
  pwdFormRef.value?.resetFields()
}

async function handleChangePassword() {
  if (!pwdFormRef.value) return
  try {
    await pwdFormRef.value.validate()
  } catch { return }
  pwdSubmitting.value = true
  try {
    await changePassword({ oldPassword: pwdForm.oldPassword, newPassword: pwdForm.newPassword })
    ElMessage.success('密码修改成功，请重新登录')
    pwdDialogVisible.value = false
    userStore.logout()
    router.push('/login')
  } catch { /* request.js 已统一提示 */ } finally { pwdSubmitting.value = false }
}

async function handleDeleteAccount() {
  let password
  try {
    const { value } = await ElMessageBox.prompt(
      '注销后，您的对话、上传文件、监测数据、分析记录与预警报告将全部永久删除且不可恢复。请输入当前密码以确认注销。',
      '注销账户',
      {
        confirmButtonText: '确认注销', cancelButtonText: '取消', type: 'warning',
        inputType: 'password', inputPlaceholder: '请输入当前密码',
        inputValidator: v => (v && v.length > 0) ? true : '请输入当前密码'
      }
    )
    password = value
  } catch { return }
  deleting.value = true
  try {
    await deleteAccount(password)
    ElMessage.success('账号已注销')
    userStore.logout()
    router.push('/login')
  } catch { /* request.js 已统一提示 */ } finally { deleting.value = false }
}
</script>

<style scoped>
.stat-card { text-align: center; padding: 10px 0; }
.stat-label { font-size: 14px; color: #999; }
.stat-value { font-size: 36px; font-weight: bold; margin: 8px 0; }
.stat-value.stat-date { font-size: 18px; word-break: break-all; }
.stat-desc { font-size: 13px; color: #666; }
.memory-header { display: flex; align-items: center; justify-content: space-between; gap: 12px; }
.memory-tip { color: #999; font-size: 12px; font-weight: normal; }
.danger-zone { display: flex; align-items: center; justify-content: space-between; gap: 12px; }
.setting-row { display: flex; align-items: center; justify-content: space-between; gap: 12px; }
.danger-tip { color: #999; font-size: 13px; }
</style>