<template>
  <div>
    <el-card shadow="never">
      <!-- 第一行：常用筛选 + 操作按钮 -->
      <div class="filter-row">
        <el-input v-model="query.keyword" placeholder="项目名/客户/编号/SPM" class="f-w-lg" clearable @keyup.enter="load" @clear="load" />
        <el-select v-model="query.status" placeholder="状态" clearable class="f-w-sm">
          <el-option v-for="(v,k) in statusMap" :key="k" :label="v" :value="k" />
        </el-select>
        <el-select v-model="query.region" placeholder="所属区域或行业" clearable class="f-w-md">
          <el-option v-for="r in regions" :key="r" :label="r" :value="r" />
        </el-select>
        <el-select v-model="query.tester" placeholder="测试人员" clearable filterable class="f-w-md">
          <el-option v-for="t in testerOptions" :key="t" :label="t" :value="t" />
        </el-select>
        <el-select v-model="query.testType" placeholder="测试类型" clearable class="f-w-md">
          <el-option v-for="d in dicts.test_type" :key="d.dictValue" :label="d.dictLabel" :value="d.dictValue" />
        </el-select>
        <el-select v-model="query.deviceType" placeholder="测试设备" clearable filterable class="f-w-md">
          <el-option v-for="d in deviceOptions" :key="d" :label="d" :value="d" />
        </el-select>
        <div class="filter-actions">
          <el-button type="primary" @click="load"><el-icon><Search /></el-icon>查询</el-button>
          <el-button @click="resetQuery">重置</el-button>
          <el-popover placement="bottom-end" width="220" trigger="click">
            <template #reference>
              <el-button><el-icon><SetUp /></el-icon>列设置</el-button>
            </template>
            <div style="max-height:300px;overflow-y:auto">
              <el-checkbox v-for="col in allColumns" :key="col.prop" v-model="col.visible" style="display:block;margin-bottom:4px">{{ col.label }}</el-checkbox>
            </div>
          </el-popover>
          <el-button type="success" @click="handleExport"><el-icon><Download /></el-icon>导出Excel</el-button>
        </div>
      </div>
      <!-- 第二行：更多筛选（折叠） -->
      <div class="filter-row filter-more">
        <el-select v-model="query.period" placeholder="测试周期" clearable class="f-w-md">
          <el-option label="7天内" value="LE7" />
          <el-option label="8-15天" value="8-15" />
          <el-option label="16-30天" value="16-30" />
          <el-option label="31-90天" value="31-90" />
          <el-option label="90天以上" value="GT90" />
        </el-select>
        <el-select v-model="query.bidStatus" placeholder="招标状态" clearable class="f-w-md" @change="load">
          <el-option v-for="d in dicts.bid_status" :key="d.dictValue" :label="d.dictLabel" :value="d.dictValue" />
        </el-select>
        <el-select v-model="query.isKeyProject" placeholder="重点项目" clearable class="f-w-md" @change="load">
          <el-option label="重点项目" :value="1" />
          <el-option label="非重点项目" :value="0" />
        </el-select>
        <div class="date-range">
          <el-date-picker v-model="query.testStartFrom" type="date" placeholder="测试开始时间" value-format="YYYY-MM-DD" class="f-w-date" @change="load" />
          <span class="date-sep">至</span>
          <el-date-picker v-model="query.testStartTo" type="date" placeholder="测试结束时间" value-format="YYYY-MM-DD" class="f-w-date" @change="load" />
        </div>
      </div>
      <el-table :data="list" v-loading="loading" stripe :key="tableKey">
        <template v-for="col in visibleColumns" :key="col.prop">
          <el-table-column :prop="col.prop" :label="col.label" :width="colWidths[col.prop]" :min-width="col.minWidth" :show-overflow-tooltip="col.tooltip !== false">
            <template #header>
              <div class="col-header">
                <span>{{ col.label }}</span>
                <span class="col-resize-handle" @mousedown="(e) => startResize(e, col.prop)"></span>
              </div>
            </template>
            <template v-if="col.custom" #default="{ row }">
              <template v-if="col.prop === 'status'">
                <el-tag :type="statusType(row.status)">{{ statusMap[row.status] || row.status }}</el-tag>
              </template>
              <template v-else-if="col.prop === 'isKeyProject'">
                <el-tag v-if="row.isKeyProject === 1" type="danger" size="small">重点</el-tag>
              </template>
              <template v-else-if="col.prop === 'updateTime'">
                {{ formatDateTime(row.updateTime) }}
              </template>
              <template v-else-if="col.prop === 'closeReason'">
                {{ row.status === 'CLOSED' ? row.closeReason : '' }}
              </template>
              <template v-else-if="col.prop === 'testType'">
                {{ formatTestType(row.testType) }}
              </template>
            </template>
          </el-table-column>
        </template>
        <el-table-column label="操作" :width="colWidths.__ops || 260" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" size="small" @click="$router.push(`/project/${row.id}`)">详情</el-button>
            <el-button v-if="canManageClosedRow(row)" link type="primary" size="small" @click="$router.push(`/project/${row.id}?edit=1`)">修改</el-button>
            <el-button v-if="canCloseRow(row)" link type="warning" size="small" @click="openCloseDialog(row)">关闭</el-button>
            <el-button v-if="canManageClosedRow(row)" link type="success" size="small" :loading="restartingId === row.id" @click="handleRestart(row)">重新启动</el-button>
            <el-button v-if="canDeleteRow(row)" link type="danger" size="small" @click="handleDelete(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <el-pagination style="margin-top:16px;justify-content:flex-end" background layout="total,prev,pager,next,sizes" :total="total" :page-size="query.pageSize" :current-page="query.pageNum" :page-sizes="[10,20,50]" @current-change="(p) => { query.pageNum = p; load() }" @size-change="(s) => { query.pageSize = s; load() }" />
    </el-card>
    <el-dialog v-model="closeVisible" title="关闭项目" width="560px" :close-on-click-modal="false">
      <el-alert type="warning" :closable="false" show-icon style="margin-bottom:16px">
        <template #title>关闭表示项目未测试完成，后续不再测试</template>
        <template #default>关闭后不能填写进展或上传报告，项目名下借用的资源会自动回收；如测试计划恢复，可修改项目信息并重新启动。</template>
      </el-alert>
      <div style="margin-bottom:12px">项目：<strong>{{ closeForm.projectName }}</strong></div>
      <el-form label-position="top" @submit.prevent>
        <el-form-item label="关闭理由" required>
          <el-input v-model="closeForm.closeReason" type="textarea" :rows="4" maxlength="500" show-word-limit placeholder="请说明未测试完成及后续不再测试的原因" @keydown.ctrl.enter="confirmClose" />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="closeVisible = false">取消</el-button>
        <el-button type="danger" :loading="closeSaving" @click="confirmClose">确认关闭</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, computed, watch, onMounted, onActivated } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { getProjectPage, deleteProject, closeProject, restartProject, getAllDict, getDimensionStats, exportProjects } from '../../api'
import { useUserStore } from '../../store/user'
import { formatDateTime, formatTestType } from '../../utils/format'
import { Search, SetUp, Download } from '@element-plus/icons-vue'

defineOptions({ name: 'ProjectList' })

const loading = ref(false)
const list = ref([])
const total = ref(0)
const query = ref({ pageNum: 1, pageSize: 20, status: '', region: '', keyword: '', tester: '', testType: '', deviceType: '', period: '', testStartFrom: '', testStartTo: '', bidStatus: '', isKeyProject: '' })
const regions = ref(['北京','上海','浙江','江苏','广东','四川','安徽','湖北','湖南','深圳','山东','天津','重庆','福建','吉林','甘肃','贵州','辽宁','广西','西安','成都','武汉','东北'])
const dicts = ref({})
const testerOptions = ref([])
const deviceOptions = ref([])
const tableKey = ref(0)

const userStore = useUserStore()
// 列设置/列宽按用户隔离的存储key(不同账号登录同浏览器各自独立)
const uid = userStore.userId || 'anon'
const COL_KEY = `project_columns_${uid}`
const WIDTH_KEY = `project_col_widths_${uid}`
const WIDTH_VER_KEY = `project_col_widths_ver_${uid}`
// 管理员/资源管理员/FAE负责人可删任意项目；已关闭(撤回)项目创建人可删
const canDeleteRow = (row) => {
  if (userStore.hasRole('ADMIN') || userStore.hasRole('RESOURCE_ADMIN') || userStore.hasRole('FAE_LEADER')) return true
  return row.status === 'CLOSED' && String(row.createBy) === String(userStore.userId)
}
const canCloseRow = (row) => {
  if (!['NOT_START', 'IN_PROGRESS', 'PAUSED'].includes(row.status)) return false
  if (userStore.hasRole('ADMIN')) return true
  return String(row.testerIds || '').split(',').map(s => s.trim()).includes(String(userStore.userId))
}
const canManageClosedRow = (row) => {
  if (row.status !== 'CLOSED') return false
  if (userStore.hasRole('ADMIN')) return true
  return String(row.testerIds || '').split(',').map(s => s.trim()).includes(String(userStore.userId))
}
const closeVisible = ref(false)
const closeSaving = ref(false)
const closeForm = ref({ id: null, projectName: '', closeReason: '' })
const restartingId = ref(null)

const statusMap = { NOT_START: '未开始', IN_PROGRESS: '进行中', PAUSED: '暂停', COMPLETED: '已完成', CLOSED: '关闭', REJECTED: '已驳回' }
const statusType = (s) => ({ NOT_START: 'info', IN_PROGRESS: 'warning', PAUSED: 'warning', COMPLETED: 'success', CLOSED: 'info', REJECTED: 'danger' }[s] || '')

// ===== 列自定义 =====
// 列定义版本：新增/调整列时递增，使旧的列宽缓存失效
const COL_DEF_VERSION = '3'

const defaultColumns = [
  { prop: 'projectNo', label: '项目编号', width: 130, visible: true },
  { prop: 'spmNo', label: 'SPM号', width: 110, visible: false },
  { prop: 'customerName', label: '客户名称', width: 150, minWidth: 140, visible: true },
  { prop: 'projectName', label: '项目名称', width: 220, minWidth: 180, visible: true },
  { prop: 'region', label: '所属区域或行业', width: 130, visible: true },
  { prop: 'projectStage', label: '项目阶段', width: 90, visible: true },
  { prop: 'bidStatus', label: '招标状态', width: 90, visible: true },
  { prop: 'salesName', label: '销售', width: 90, visible: true },
  { prop: 'presalesName', label: '售前', width: 90, visible: false },
  { prop: 'testerNames', label: '测试人员', width: 120, visible: true },
  { prop: 'testType', label: '测试类型', width: 110, visible: false, custom: true },
  { prop: 'deviceType', label: '测试设备', width: 110, visible: false },
  { prop: 'status', label: '状态', width: 90, visible: true, custom: true, tooltip: false },
  { prop: 'closeReason', label: '关闭理由', width: 220, visible: false, custom: true },
  { prop: 'isKeyProject', label: '重点', width: 70, visible: true, custom: true, tooltip: false },
  { prop: 'testStartTime', label: '开始时间', width: 110, visible: false },
  { prop: 'testEndTime', label: '结束时间', width: 110, visible: false },
  { prop: 'updateTime', label: '更新时间', width: 160, visible: true, custom: true, tooltip: false }
]

const allColumns = ref(loadColumns())
const colWidths = ref(loadColWidths())

function loadColumns() {
  try {
    const saved = JSON.parse(localStorage.getItem(COL_KEY) || 'null')
    if (Array.isArray(saved)) {
      return defaultColumns.map(dc => {
        const s = saved.find(x => x.prop === dc.prop)
        return { ...dc, visible: s ? s.visible : dc.visible }
      })
    }
  } catch {}
  return defaultColumns.map(c => ({ ...c }))
}

function loadColWidths() {
  const w = {}
  defaultColumns.forEach(c => { w[c.prop] = c.width })
  try {
    // 列定义变更时通过版本号让旧宽度缓存失效
    const ver = localStorage.getItem(WIDTH_VER_KEY)
    if (ver !== COL_DEF_VERSION) {
      localStorage.removeItem(WIDTH_KEY)
      localStorage.setItem(WIDTH_VER_KEY, COL_DEF_VERSION)
      return w
    }
    const saved = JSON.parse(localStorage.getItem(WIDTH_KEY) || 'null')
    // 以默认宽度为基准合并用户自定义宽度，保证新增列有默认宽度
    if (saved) return { ...w, ...saved }
  } catch {}
  return w
}

const visibleColumns = computed(() => allColumns.value.filter(c => c.visible))

const saveColumns = () => {
  localStorage.setItem(COL_KEY, JSON.stringify(allColumns.value.map(c => ({ prop: c.prop, visible: c.visible }))))
}
watch(allColumns, saveColumns, { deep: true })

// ===== 列宽拖动 =====
let resizeState = null
const startResize = (e, prop) => {
  e.preventDefault()
  e.stopPropagation()
  const startX = e.clientX
  const startWidth = colWidths.value[prop] || 100
  resizeState = { prop, startX, startWidth }
  document.addEventListener('mousemove', onResizing)
  document.addEventListener('mouseup', stopResize)
}
const onResizing = (e) => {
  if (!resizeState) return
  const diff = e.clientX - resizeState.startX
  const newWidth = Math.max(60, resizeState.startWidth + diff)
  colWidths.value[resizeState.prop] = newWidth
}
const stopResize = () => {
  if (resizeState) {
    localStorage.setItem(WIDTH_KEY, JSON.stringify(colWidths.value))
  }
  resizeState = null
  document.removeEventListener('mousemove', onResizing)
  document.removeEventListener('mouseup', stopResize)
}

const load = async () => {
  loading.value = true
  try {
    const res = await getProjectPage(query.value)
    list.value = res.data.records
    total.value = res.data.total
  } finally {
    loading.value = false
  }
}

const resetQuery = () => {
  query.value = { pageNum: 1, pageSize: query.value.pageSize, status: '', region: '', keyword: '', tester: '', testType: '', deviceType: '', period: '', testStartFrom: '', testStartTo: '', bidStatus: '', isKeyProject: '' }
  load()
}

const loadFilterOptions = async () => {
  const [dictRes, testerRes, deviceRes] = await Promise.all([
    getAllDict(),
    getDimensionStats('tester'),
    getDimensionStats('deviceType')
  ])
  dicts.value = dictRes.data
  testerOptions.value = Object.keys(testerRes.data || {})
  deviceOptions.value = Object.keys(deviceRes.data || {})
}

const openCloseDialog = (row) => {
  closeForm.value = { id: row.id, projectName: row.projectName, closeReason: '' }
  closeVisible.value = true
}

const confirmClose = async () => {
  const reason = String(closeForm.value.closeReason || '').trim()
  if (!reason) {
    ElMessage.warning('请填写关闭理由')
    return
  }
  closeSaving.value = true
  try {
    await closeProject({ id: closeForm.value.id, closeReason: reason })
    ElMessage.success('项目已关闭')
    closeVisible.value = false
    await load()
  } finally {
    closeSaving.value = false
  }
}

const handleRestart = async (row) => {
  await ElMessageBox.confirm(
    `重新启动后项目【${row.projectName}】将恢复为“进行中”，可继续填写进展、上传报告。确认重新启动吗？`,
    '重新启动项目',
    { confirmButtonText: '确认启动', cancelButtonText: '取消', type: 'warning' }
  )
  restartingId.value = row.id
  try {
    await restartProject({ id: row.id })
    ElMessage.success('项目已重新启动')
    await load()
  } finally {
    restartingId.value = null
  }
}

const handleDelete = async (row) => {
  await ElMessageBox.confirm(`确认删除项目【${row.projectName}】？将同时删除该项目的进展记录和测试报告，不可恢复！`, '警告', { type: 'error', confirmButtonText: '删除', cancelButtonText: '取消' })
  await deleteProject(row.id)
  ElMessage.success('项目已删除')
  load()
}

const handleExport = async () => {
  try {
    const params = {}
    if (query.value.status) params.status = query.value.status
    if (query.value.region) params.region = query.value.region
    const resp = await exportProjects(params)
    if (resp.data.type && resp.data.type.includes('application/json')) {
      const text = await resp.data.text()
      const json = JSON.parse(text)
      ElMessage.error(json.msg || '导出失败')
      return
    }
    const blob = new Blob([resp.data])
    const url = window.URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = `项目清单_${new Date().toISOString().slice(0,10)}.xlsx`
    document.body.appendChild(a)
    a.click()
    document.body.removeChild(a)
    window.URL.revokeObjectURL(url)
  } catch (e) { /* request.js 已统一提示 */ }
}

onMounted(() => { load(); loadFilterOptions() })
// keep-alive 缓存后从详情返回时触发：保留当前筛选/分页，仅刷新数据
onActivated(() => { load() })
</script>

<style scoped>
.filter-row { display: flex; flex-wrap: wrap; align-items: center; gap: 8px; margin-bottom: 12px; }
.filter-more { padding-top: 12px; border-top: 1px dashed #e4e7ed; }
.f-w-lg { width: 220px; }
.f-w-md { width: 130px; }
.f-w-sm { width: 100px; }
.f-w-date { width: 150px; }
.date-range { display: inline-flex; align-items: center; gap: 6px; }
.date-sep { color: #909399; font-size: 13px; }
.filter-actions { margin-left: auto; display: flex; gap: 8px; }
.col-header { display: flex; align-items: center; justify-content: space-between; }
.col-resize-handle { display: inline-block; width: 8px; height: 20px; cursor: col-resize; border-right: 2px solid #dcdfe6; margin-left: 4px; }
.col-resize-handle:hover { border-right-color: #409eff; }
</style>
