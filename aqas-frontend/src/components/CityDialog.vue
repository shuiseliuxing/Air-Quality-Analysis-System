<template>
  <el-dialog v-model="visible" title="设置城市" width="450px">
    <el-form label-width="100px">
      <el-form-item label="省/市/区">
        <el-cascader
          ref="cascaderRef"
          v-model="form.region"
          :props="{ lazy: true, lazyLoad: loadRegions }"
          placeholder="请选择省市区"
          style="width: 100%"
          clearable
          @change="handleRegionChange"
        />
      </el-form-item>
      <el-form-item label="当前城市">
        <el-input v-model="form.displayCity" disabled placeholder="选择省市区后自动填充" />
      </el-form-item>
      <el-form-item>
        <div style="display: flex; gap: 8px; width: 100%">
          <el-button @click="requestGeolocation" :icon="Location" :loading="locating" style="flex: 1">
            自动定位
          </el-button>
        </div>
      </el-form-item>
      <el-form-item>
        <el-alert type="info" :closable="false" show-icon>
          <template #title>
            点击"自动定位"会请求浏览器定位授权，优先高精度（可能需数秒）
          </template>
        </el-alert>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" @click="handleSave">保存</el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { ref, reactive, computed, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { Location } from '@element-plus/icons-vue'
import { updateUserCity, updateLocationFromCoordinates } from '../api/auth'
import { cityLabel } from '../utils/city'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  city: { type: String, default: '' }
})
const emit = defineEmits(['update:modelValue', 'saved', 'located'])

const visible = computed({
  get: () => props.modelValue,
  set: v => emit('update:modelValue', v)
})

const cascaderRef = ref(null)
const locating = ref(false)
const form = reactive({ region: [], displayCity: '' })
// 自动定位会立即写回后端，本地暂存 GPS 复合串，取消对话框也不丢失已定位结果
const currentCity = ref('')

watch(visible, (val) => {
  if (val) {
    form.region = []
    currentCity.value = props.city || ''
    form.displayCity = cityLabel(currentCity.value)
  }
})

// 懒加载模式下选项数据存在 cascader 内部 store，外部 options 始终为空，
// 只能从组件取选中节点的 pathLabels，遍历外部 options 拿不到标签
function handleRegionChange() {
  const node = cascaderRef.value?.getCheckedNodes()?.[0]
  form.displayCity = node ? node.pathLabels.join(' / ') : ''
}

async function loadRegions(node, resolve) {
  if (node.level === 0) {
    try {
      const res = await fetch('https://geo.datav.aliyun.com/areas_v3/bound/100000_full.json')
      const data = await res.json()
      const provinces = data.features.map(f => ({
        value: f.properties.adcode,
        label: f.properties.name,
        leaf: false
      }))
      resolve(provinces)
    } catch (e) {
      console.error('加载省份数据失败', e)
      resolve([])
    }
  } else if (node.level === 1) {
    try {
      const res = await fetch(`https://geo.datav.aliyun.com/areas_v3/bound/${node.value}_full.json`)
      const data = await res.json()
      const cities = data.features.map(f => ({
        value: f.properties.adcode,
        label: f.properties.name,
        leaf: f.properties.level !== 'city'
      }))
      resolve(cities)
    } catch (e) {
      console.error('加载城市数据失败', e)
      resolve([])
    }
  } else if (node.level === 2) {
    try {
      const res = await fetch(`https://geo.datav.aliyun.com/areas_v3/bound/${node.value}_full.json`)
      const data = await res.json()
      const districts = data.features.map(f => ({
        value: f.properties.adcode,
        label: f.properties.name,
        leaf: true
      }))
      resolve(districts)
    } catch (e) {
      console.error('加载区县数据失败', e)
      resolve([])
    }
  } else {
    resolve([])
  }
}

async function requestGeolocation() {
  if (!navigator.geolocation) {
    ElMessage.warning('浏览器不支持地理定位')
    return
  }

  locating.value = true
  try {
    const position = await new Promise((resolve, reject) => {
      // 高精度 + 零缓存：WiFi/IP 粗定位和复用 10 分钟旧 fix 是定位飘忽的主因
      navigator.geolocation.getCurrentPosition(resolve, reject, {
        enableHighAccuracy: true,
        timeout: 15000,
        maximumAge: 0
      })
    })

    const { longitude, latitude, accuracy } = position.coords

    try {
      const res = await updateLocationFromCoordinates(longitude, latitude)
      if (res.data && res.data.city) {
        // 清掉可能残留的手动选择，保存时走 GPS 分支保留精确坐标
        form.region = []
        currentCity.value = res.data.city
        form.displayCity = res.data.cityName
        // 定位虽已写回后端，但设置流程未经用户确认，只发 located 更新展示，不发 saved
        emit('located', res.data.city)
        // 误差半径公里级说明拿到的是 WiFi/IP 粗定位：仍写回，但提醒手动纠正
        if (Number.isFinite(accuracy) && accuracy > 5000) {
          ElMessage.warning(`定位精度较低，已暂存为 ${res.data.cityName}，建议手动选择省市区`)
        } else {
          ElMessage.success(`定位成功：${res.data.cityName}`)
        }
      } else {
        ElMessage.warning('定位成功但无法获取城市，请手动选择')
      }
    } catch (e) {
      console.error('反向地理编码失败', e)
      ElMessage.warning('反向地理编码失败，请手动选择省市区')
    }
  } catch (e) {
    if (e.code === 1) {
      ElMessage.warning('您拒绝了定位请求，请手动选择省市区')
    } else if (e.code === 2) {
      ElMessage.warning('定位不可用，请手动选择省市区')
    } else if (e.code === 3) {
      ElMessage.warning('定位超时，可重试或手动选择省市区')
    } else {
      ElMessage.warning('定位失败，请手动选择省市区')
    }
  } finally {
    locating.value = false
  }
}

async function handleSave() {
  // 手动选择存“上级市/区”两段供后端 GeoAPI adm 消歧重名区县；未重选则保留原值（含自动定位的精确坐标复合串）
  let cityToSave
  if (form.region.length > 0) {
    const node = cascaderRef.value?.getCheckedNodes()?.[0]
    const labels = node ? node.pathLabels : []
    cityToSave = labels.length >= 2 ? labels.slice(-2).join('/') : (labels[0] || '')
  } else {
    cityToSave = currentCity.value || ''
  }

  if (!cityToSave) {
    ElMessage.warning('请选择省市区或使用自动定位')
    return
  }

  try {
    await updateUserCity(cityToSave)
    currentCity.value = cityToSave
    emit('saved', cityToSave)
    visible.value = false
    ElMessage.success(`城市已设置为：${cityLabel(cityToSave)}`)
  } catch (e) {
    ElMessage.error('更新城市失败')
  }
}
</script>