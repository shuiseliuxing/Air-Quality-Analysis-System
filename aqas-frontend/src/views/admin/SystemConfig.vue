<template>
  <el-card>
    <template #header><span>系统配置</span></template>
    <div v-loading="loading">
      <el-alert
        type="info" :closable="false" show-icon style="margin-bottom: 12px"
        title="以下为实际生效的运行参数：数据文件上传大小上限、数据分析阈值与每用户每日AI调用限额。AI / 天气 / 知识库的密钥与模型配置由环境变量管理，不在此页。"
      />
      <el-table :data="configs" stripe border>
        <el-table-column prop="configKey" label="配置项" width="250" />
        <el-table-column prop="configValue" label="值" width="300">
          <template #default="{ row }">
            <el-input v-model="row.configValue" size="small" />
          </template>
        </el-table-column>
        <el-table-column prop="description" label="说明" />
      </el-table>
      <div style="margin-top: 16px; text-align: right">
        <el-button type="primary" :loading="saving" @click="handleSave">保存配置</el-button>
      </div>
    </div>
  </el-card>
</template>

<script setup>
import { ref, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { getConfig, updateConfig } from '../../api/admin'

const loading = ref(false)
const saving = ref(false)
const configs = ref([])

onMounted(async () => { await loadConfigs() })

async function loadConfigs() {
  loading.value = true
  try {
    const res = await getConfig()
    configs.value = res.data
  } finally {
    loading.value = false
  }
}

async function handleSave() {
  saving.value = true
  try {
    const toUpdate = configs.value.map(c => ({ configKey: c.configKey, configValue: c.configValue }))
    await updateConfig(toUpdate)
    ElMessage.success('配置已保存')
  } finally {
    saving.value = false
  }
}
</script>