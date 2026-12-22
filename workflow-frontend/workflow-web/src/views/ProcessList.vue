<template>
  <div class="process-list">
    <el-card>
      <!-- 查询条件 -->
      <el-form :model="queryParams" inline class="search-form">
        <el-form-item label="流程名称">
          <el-input v-model="queryParams.keyword" placeholder="名称/标识" clearable @keyup.enter="handleSearch" />
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="queryParams.status" placeholder="全部状态" clearable style="width: 120px">
            <el-option label="草稿" value="DRAFT" />
            <el-option label="已发布" value="PUBLISHED" />
            <el-option label="已禁用" value="DISABLED" />
          </el-select>
        </el-form-item>
        <el-form-item label="分类">
          <el-input v-model="queryParams.category" placeholder="请输入分类" clearable @keyup.enter="handleSearch" />
        </el-form-item>
        <el-form-item>
          <el-button type="primary" @click="handleSearch">
            <el-icon><Search /></el-icon>查询
          </el-button>
          <el-button @click="handleReset">重置</el-button>
        </el-form-item>
      </el-form>
      <div class="table-toolbar">
        <el-button type="primary" @click="handleCreate">
          <el-icon><Plus /></el-icon>新建流程
        </el-button>
      </div>
      <PageState
        v-if="fetchError"
        type="error"
        title="流程列表加载失败"
        :description="fetchError"
        retryable
        @retry="fetchData"
      />
      <PageState
        v-else-if="!loading && processList.length === 0"
        type="empty"
        title="没有找到流程"
        description="可调整筛选条件，或创建一个新的流程草稿。"
      />
      <el-table v-else :data="processList" v-loading="loading" stripe>
        <el-table-column prop="processName" label="流程名称" min-width="170" show-overflow-tooltip />
        <el-table-column prop="processKey" label="流程标识" min-width="170" show-overflow-tooltip />
        <el-table-column prop="category" label="分类" min-width="120" show-overflow-tooltip />
        <el-table-column prop="version" label="当前版本" width="90">
          <template #default="{ row }">
            <el-tag v-if="row.version > 0" type="info">v{{ row.version }}</el-tag>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column prop="status" label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="getStatusType(row.status)">
              {{ getStatusText(row.status) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="updatedAt" label="更新时间" min-width="150">
          <template #default="{ row }">
            {{ formatDate(row.updatedAt) }}
          </template>
        </el-table-column>
        <el-table-column label="操作" width="240" fixed="right">
          <template #default="{ row }">
            <div class="table-row-actions">
              <el-button link type="primary" @click="handleDesign(row)">设计</el-button>
              <el-button link type="primary" @click="handleEdit(row)">编辑</el-button>
              <el-button
                v-if="row.status === 'DRAFT' || row.status === 'DISABLED' || row.hasUnpublishedChanges"
                link
                type="success"
                @click="handlePublish(row)"
              >
                {{ row.status === 'PUBLISHED' ? '发布新版本' : '发布' }}
              </el-button>
              <el-button
                v-if="row.status === 'PUBLISHED'"
                link
                type="warning"
                @click="handleDisable(row)"
              >
                禁用
              </el-button>
              <el-dropdown trigger="click" placement="bottom-end">
                <el-button link type="primary" aria-label="更多流程操作" title="更多流程操作">
                  <el-icon><MoreFilled /></el-icon>
                </el-button>
                <template #dropdown>
                  <el-dropdown-menu>
                    <el-dropdown-item @click="handleViewVersions(row)">
                      <span class="more-action-info">历史</span>
                    </el-dropdown-item>
                    <el-dropdown-item divided @click="handleDelete(row)">
                      <span class="more-action-danger">删除</span>
                    </el-dropdown-item>
                  </el-dropdown-menu>
                </template>
              </el-dropdown>
            </div>
          </template>
        </el-table-column>
      </el-table>

      <!-- 分页 -->
      <el-pagination
        v-model:current-page="queryParams.pageNum"
        v-model:page-size="queryParams.pageSize"
        :page-sizes="[10, 20, 50, 100]"
        :total="total"
        layout="total, sizes, prev, pager, next, jumper"
        class="pagination"
        @size-change="handleSizeChange"
        @current-change="handleCurrentChange"
      />
    </el-card>
    
    <!-- 新建/编辑对话框 -->
    <el-dialog
      v-model="dialogVisible"
      :title="dialogTitle"
      class="process-basic-dialog"
      width="640px"
    >
      <el-form
        ref="formRef"
        :model="formData"
        :rules="formRules"
        label-width="110px"
      >
        <el-form-item label="流程名称" prop="processName">
          <el-input v-model="formData.processName" placeholder="请输入流程名称" />
        </el-form-item>
        <el-form-item label="流程标识" prop="processKey">
          <el-input 
            v-model="formData.processKey" 
            placeholder="请输入流程标识"
            :disabled="isEdit"
          />
          <div class="field-help">
            用于流程定义、实体绑定和系统集成；创建后不可修改。建议使用字母开头的英文标识。
          </div>
        </el-form-item>
        <el-form-item label="分类" prop="category">
          <el-input v-model="formData.category" placeholder="请输入分类" />
        </el-form-item>
        <el-form-item label="默认待办优先级" prop="defaultTaskPriority">
          <el-select v-model="formData.defaultTaskPriority" style="width: 100%">
            <el-option
              v-for="option in TASK_PRIORITY_OPTIONS"
              :key="option.value"
              :label="option.label"
              :value="option.value"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="描述" prop="description">
          <el-input 
            v-model="formData.description" 
            type="textarea" 
            :rows="3"
            placeholder="请输入描述"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" @click="handleSubmit" :loading="submitting">
          {{ isEdit ? '保存基本信息' : '创建流程草稿' }}
        </el-button>
      </template>
    </el-dialog>
    
    <!-- 版本历史对话框 -->
    <el-dialog
      v-model="versionDialogVisible"
      title="版本历史"
      width="900px"
    >
      <el-table :data="versionList" v-loading="versionLoading" stripe>
        <el-table-column prop="version" label="版本号" width="80">
          <template #default="{ row }">
            <el-tag type="info">v{{ row.version }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="versionDescription" label="版本说明" min-width="180">
          <template #default="{ row }">
            {{ row.versionDescription || '-' }}
          </template>
        </el-table-column>
        <el-table-column prop="publishedAt" label="发布时间" min-width="140">
          <template #default="{ row }">
            {{ formatDate(row.publishedAt) }}
          </template>
        </el-table-column>
        <el-table-column label="流程动作" width="100">
          <template #default="{ row }">
            <el-button link type="primary" @click="handleViewVersionActions(row)">
              查看({{ row.actionCount || 0 }})
            </el-button>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="120" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click="handleViewVersionDetail(row)">查看</el-button>
            <el-button link type="danger" @click="handleDeleteVersion(row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-dialog>
    
    <!-- 版本流程动作对话框 -->
    <el-dialog
      v-model="versionActionsVisible"
      title="版本流程动作"
      width="1100px"
    >
      <el-table :data="versionActions" v-loading="versionActionsLoading" stripe>
        <el-table-column prop="sortOrder" label="顺序" width="60">
          <template #default="{ row }">
            {{ row.sortOrder + 1 }}
          </template>
        </el-table-column>
        <el-table-column prop="actionName" label="动作名称" min-width="120" />
        <el-table-column prop="scopeType" label="位置" width="120">
          <template #default="{ row }">
            {{ row.scopeType === 'PROCESS' ? '全局流程' : row.scopeType === 'NODE' ? '节点' : '连线' }}
          </template>
        </el-table-column>
        <el-table-column prop="triggerTiming" label="执行时机" min-width="160" />
        <el-table-column prop="executionMode" label="执行方式" width="130">
          <template #default="{ row }">
            {{ row.executionMode === 'AFTER_COMMIT' ? '提交后执行' : '事务内执行' }}
          </template>
        </el-table-column>
        <el-table-column prop="interfaceName" label="接口" min-width="150">
          <template #default="{ row }">
            <code>{{ row.interfaceName }}</code>
          </template>
        </el-table-column>
        <el-table-column prop="enabled" label="状态" width="80">
          <template #default="{ row }">
            <el-tag :type="row.enabled ? 'success' : 'info'" size="small">
              {{ row.enabled ? '启用' : '禁用' }}
            </el-tag>
          </template>
        </el-table-column>
      </el-table>
      <div v-if="versionActions.length === 0" class="empty-actions">
        <el-empty description="该版本暂无流程动作" />
      </div>
    </el-dialog>
    
    <!-- 版本详情对话框（只读） -->
    <el-dialog
      v-model="versionDetailVisible"
      title="版本详情（只读）"
      width="700px"
    >
      <el-descriptions :column="1" border>
        <el-descriptions-item label="版本号">v{{ currentVersion?.version }}</el-descriptions-item>
        <el-descriptions-item label="流程名称">{{ currentVersion?.processName }}</el-descriptions-item>
        <el-descriptions-item label="流程标识">{{ currentVersion?.processKey }}</el-descriptions-item>
        <el-descriptions-item label="版本说明">{{ currentVersion?.versionDescription || '-' }}</el-descriptions-item>
        <el-descriptions-item label="发布时间">{{ formatDate(currentVersion?.publishedAt) }}</el-descriptions-item>
        <el-descriptions-item label="发布人">{{ currentVersion?.publishedBy || '-' }}</el-descriptions-item>
      </el-descriptions>
      <div class="bpmn-preview">
        <div class="preview-title">流程图预览</div>
        <VueBpmnViewer :xml="versionBpmnXml" class="bpmn-container" />
      </div>
    </el-dialog>
    
    <!-- 发布对话框（带版本说明） -->
    <el-dialog
      v-model="publishDialogVisible"
      title="发布流程"
      width="680px"
    >
      <div v-loading="publishPreviewLoading" class="process-publish-preview">
        <el-alert
          v-if="publishPreview"
          :type="publishPreview.publishable ? 'success' : 'error'"
          :closable="false"
          show-icon
          :title="publishPreview.publishable
            ? `预检通过，${publishPreview.warningCount || 0} 个警告`
            : `预检未通过，${publishPreview.blockerCount || 0} 个阻断项`"
        />
        <el-descriptions v-if="publishPreview" :column="3" border size="small" class="publish-impact">
          <el-descriptions-item label="草稿修订">r{{ publishPreview.revision }}</el-descriptions-item>
          <el-descriptions-item label="活跃实例">
            {{ publishPreview.activeInstanceCount < 0 ? '统计失败' : publishPreview.activeInstanceCount }}
          </el-descriptions-item>
          <el-descriptions-item label="历史版本">{{ publishPreview.affectedVersionCount }}</el-descriptions-item>
          <el-descriptions-item label="新增元素">{{ publishPreview.diff?.addedElementIds?.length || 0 }}</el-descriptions-item>
          <el-descriptions-item label="修改元素">{{ publishPreview.diff?.changedElementIds?.length || 0 }}</el-descriptions-item>
          <el-descriptions-item label="删除元素">{{ publishPreview.diff?.removedElementIds?.length || 0 }}</el-descriptions-item>
        </el-descriptions>
        <div v-if="publishPreview?.issues?.length" class="publish-issues">
          <div
            v-for="issue in publishPreview.issues.slice(0, 8)"
            :key="`${issue.code}-${issue.elementId || 'global'}`"
            class="publish-issue"
          >
            <el-tag :type="issue.blocking ? 'danger' : 'warning'" size="small">
              {{ issue.blocking ? '阻断' : '警告' }}
            </el-tag>
            <span>{{ issue.elementId ? `[${issue.elementId}] ` : '' }}{{ issue.message }}</span>
          </div>
        </div>
      </div>
      <el-form :model="publishForm" label-width="100px">
        <el-form-item label="流程名称">
          <span>{{ currentProcess?.processName }}</span>
        </el-form-item>
        <el-form-item label="当前版本">
          <span>v{{ currentProcess?.version || 0 }}</span>
        </el-form-item>
        <el-form-item label="新版本">
          <span>v{{ (currentProcess?.version || 0) + 1 }}</span>
        </el-form-item>
        <el-form-item label="版本说明">
          <el-input 
            v-model="publishForm.versionDescription" 
            type="textarea" 
            :rows="3"
            placeholder="请输入版本说明（可选）"
          />
        </el-form-item>
        <SettingsSection
          title="发布后迁移"
          description="仅在需要跨环境发布时配置"
          :summary="publishForm.markForExport ? `加入导出清单 · ${publishForm.migrationTag || '待生成标记'}` : '不加入导出清单'"
          :default-expanded="false"
        >
          <el-form-item label="待导出清单">
            <el-switch v-model="publishForm.markForExport" />
            <span class="publish-tip">发布成功后自动出现在“系统管理 / 配置迁移”</span>
          </el-form-item>
          <el-form-item v-if="publishForm.markForExport" label="迁移标记">
            <el-input v-model="publishForm.migrationTag" placeholder="如 REL-20260724-001" />
          </el-form-item>
        </SettingsSection>
      </el-form>
      <template #footer>
        <el-button @click="publishDialogVisible = false">取消</el-button>
        <el-button
          type="primary"
          @click="handleConfirmPublish"
          :loading="publishing"
          :disabled="publishPreviewLoading || !publishPreview?.publishable"
        >
          发布
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, onMounted, nextTick } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import dayjs from 'dayjs'
import { Search, MoreFilled } from '@element-plus/icons-vue'
import { processApi } from '@/api/process'
import { processActionApi } from '@/api/processAction'
import VueBpmnViewer from '@/components/VueBpmnViewer.vue'
import SettingsSection from '@/components/SettingsSection.vue'
import { generateMigrationTag } from '@/utils/migrationTag'
import { showRequestError } from '@/utils/request'
import PageState from '@/components/PageState.vue'
import { DEFAULT_TASK_PRIORITY, TASK_PRIORITY_OPTIONS } from '@/shared/task-priority'

const router = useRouter()
const loading = ref(false)
const fetchError = ref('')
const processList = ref([])
const total = ref(0)
const queryParams = ref({
  keyword: '',
  status: '',
  category: '',
  pageNum: 1,
  pageSize: 10
})
const dialogVisible = ref(false)
const dialogTitle = ref('')
const isEdit = ref(false)
const submitting = ref(false)
const formRef = ref()

// 版本历史相关
const versionDialogVisible = ref(false)
const versionLoading = ref(false)
const versionList = ref([])
const currentProcess = ref(null)

// 版本详情
const versionDetailVisible = ref(false)
const currentVersion = ref(null)
const versionBpmnXml = ref('')

// 发布对话框
const publishDialogVisible = ref(false)
const publishing = ref(false)
const publishPreviewLoading = ref(false)
const publishPreview = ref(null)
const publishForm = ref({
  versionDescription: '',
  markForExport: true,
  migrationTag: generateMigrationTag()
})

// 版本流程动作
const versionActionsVisible = ref(false)
const versionActionsLoading = ref(false)
const versionActions = ref([])
const currentVersionId = ref('')

const formData = ref({
  processName: '',
  processKey: '',
  category: '',
  description: '',
  defaultTaskPriority: DEFAULT_TASK_PRIORITY
})

const formRules = {
  processName: [{ required: true, message: '请输入流程名称', trigger: 'blur' }],
  processKey: [
    { required: true, message: '请输入流程标识', trigger: 'blur' },
    { pattern: /^[a-zA-Z][a-zA-Z0-9_]*$/, message: '必须以字母开头，只能包含字母、数字、下划线', trigger: 'blur' }
  ]
}

const fetchData = async () => {
  loading.value = true
  fetchError.value = ''
  try {
    const res = await processApi.getList(queryParams.value)
    processList.value = res.records || []
    total.value = res.total || 0
  } catch (error) {
    console.error(error)
    fetchError.value = error?.message || '无法读取流程列表，请检查网络后重试'
  } finally {
    loading.value = false
  }
}

const handleSearch = () => {
  queryParams.value.pageNum = 1
  fetchData()
}

const handleReset = () => {
  queryParams.value = {
    keyword: '',
    status: '',
    category: '',
    pageNum: 1,
    pageSize: 10
  }
  fetchData()
}

const handleSizeChange = (val) => {
  queryParams.value.pageSize = val
  queryParams.value.pageNum = 1
  fetchData()
}

const handleCurrentChange = (val) => {
  queryParams.value.pageNum = val
  fetchData()
}

const getStatusType = (status) => {
  const types = {
    'DRAFT': 'info',
    'PUBLISHED': 'success',
    'DISABLED': 'danger'
  }
  return types[status] || 'info'
}

const getStatusText = (status) => {
  const texts = {
    'DRAFT': '草稿',
    'PUBLISHED': '已发布',
    'DISABLED': '已禁用'
  }
  return texts[status] || status
}

const formatDate = (date) => {
  return date ? dayjs(date).format('YYYY-MM-DD HH:mm') : '-'
}

const handleCreate = () => {
  isEdit.value = false
  dialogTitle.value = '新建流程'
  formData.value = {
    processName: '',
    processKey: '',
    category: '',
    description: '',
    defaultTaskPriority: DEFAULT_TASK_PRIORITY
  }
  dialogVisible.value = true
}

const handleEdit = (row) => {
  isEdit.value = true
  dialogTitle.value = '编辑流程'
  formData.value = {
    ...row,
    // 老流程可能没有该字段，统一回显普通档位，保存时由后端写入流程默认属性。
    defaultTaskPriority: Number(row.defaultTaskPriority ?? DEFAULT_TASK_PRIORITY)
  }
  dialogVisible.value = true
}

const handleSubmit = async () => {
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  
  submitting.value = true
  try {
    if (isEdit.value) {
      await processApi.update(formData.value.id, formData.value)
      ElMessage.success('更新成功')
    } else {
      await processApi.create(formData.value)
      ElMessage.success('创建成功')
    }
    dialogVisible.value = false
    fetchData()
  } catch (error) {
    console.error(error)
    if (error?.status === 409 && error.currentData) {
      try {
        await ElMessageBox.confirm(
          '流程基本信息已被其他人修改。是否加载服务器最新内容？取消后将保留当前输入。',
          '流程草稿冲突',
          {
            type: 'warning',
            confirmButtonText: '加载最新内容',
            cancelButtonText: '保留当前输入'
          }
        )
        formData.value = { ...error.currentData }
      } catch {
        // 保留当前输入，用户可自行复制后再加载最新版本。
      }
    }
  } finally {
    submitting.value = false
  }
}

const handleDelete = async (row) => {
  try {
    const { value } = await ElMessageBox.prompt(
      `删除前系统会校验已发布版本、运行实例、实体绑定和迁移资产。该操作不可恢复；如只需阻止新发起，请使用“禁用新发起”。请输入流程名称“${row.processName}”确认。`,
      '删除流程',
      {
        type: 'warning',
        confirmButtonText: '确认删除',
        cancelButtonText: '取消',
        inputPlaceholder: row.processName,
        inputValidator: value => value === row.processName || '输入的流程名称不一致'
      }
    )
    if (value !== row.processName) return
    await processApi.delete(row.id)
    ElMessage.success('删除成功')
    fetchData()
  } catch (error) {
    if (error !== 'cancel') {
      console.error(error)
    }
  }
}

const loadPublishPreview = async () => {
  if (!currentProcess.value?.id) return
  publishPreviewLoading.value = true
  try {
    publishPreview.value = await processApi.publishPreview(currentProcess.value.id)
  } catch (error) {
    console.error(error)
    publishPreview.value = null
  } finally {
    publishPreviewLoading.value = false
  }
}

const handlePublish = async (row) => {
  currentProcess.value = row
  publishPreview.value = null
  publishForm.value = {
    versionDescription: '',
    markForExport: true,
    migrationTag: generateMigrationTag()
  }
  publishDialogVisible.value = true
  await loadPublishPreview()
}

const handleConfirmPublish = async () => {
  if (publishForm.value.markForExport && !publishForm.value.migrationTag.trim()) {
    ElMessage.warning('加入待导出清单时必须填写迁移标记')
    return
  }
  publishing.value = true
  try {
    await processApi.publish(currentProcess.value.id, {
      ...publishForm.value,
      expectedRevision: publishPreview.value.revision,
      expectedDraftHash: publishPreview.value.draftHash,
      previewToken: publishPreview.value.previewToken
    })
    ElMessage.success('发布成功')
    publishDialogVisible.value = false
    fetchData()
  } catch (error) {
    console.error(error)
    showRequestError(error, '发布失败')
    if (error?.status === 409 || error?.errorCode === 'PROCESS_PUBLISH_PREVIEW_STALE') {
      await loadPublishPreview()
    }
  } finally {
    publishing.value = false
  }
}

const handleDisable = async (row) => {
  try {
    await ElMessageBox.confirm(
      '禁用后将阻止新流程发起；已在运行的实例仍按原发布版本继续处理。确定继续？',
      '禁用新发起',
      {
        type: 'warning',
        confirmButtonText: '确认禁用',
        cancelButtonText: '取消'
      }
    )
    await processApi.disable(row.id)
    ElMessage.success('禁用成功')
    fetchData()
  } catch (error) {
    if (error !== 'cancel') {
      console.error(error)
    }
  }
}

const handleDesign = (row) => {
  router.push(`/process/design/${row.id}`)
}

// 查看版本历史
const handleViewVersions = async (row) => {
  currentProcess.value = row
  versionDialogVisible.value = true
  versionLoading.value = true
  try {
    versionList.value = await processApi.getVersions(row.id)
  } catch (error) {
    console.error(error)
    ElMessage.error('获取版本历史失败')
  } finally {
    versionLoading.value = false
  }
}

// 查看版本详情
const handleViewVersionDetail = async (row) => {
  currentVersion.value = row
  versionBpmnXml.value = row.bpmnXml || ''
  versionDetailVisible.value = true
}

// 查看版本流程动作
const handleViewVersionActions = async (row) => {
  currentVersionId.value = row.id
  versionActionsVisible.value = true
  versionActionsLoading.value = true
  
  try {
    const res = await processActionApi.findPublishedActions(row.id)
    versionActions.value = res || []
  } catch (error) {
    console.error(error)
    ElMessage.error('获取流程动作失败')
  } finally {
    versionActionsLoading.value = false
  }
}

// 删除版本
const handleDeleteVersion = async (row) => {
  try {
    await ElMessageBox.confirm('删除后该版本的流程图和版本动作不可恢复；运行中实例不会被自动迁移。确定继续？', '删除流程版本', {
      type: 'warning',
      confirmButtonText: '确认删除',
      cancelButtonText: '取消'
    })
    
    await processApi.deleteVersion(row.id)
    ElMessage.success('版本已删除')
    // 刷新版本列表
    if (currentProcess.value) {
      handleViewVersions(currentProcess.value)
    }
  } catch (error) {
    if (error !== 'cancel') {
      console.error(error)
      ElMessage.error('删除失败')
    }
  }
}

onMounted(() => {
  fetchData()
})
</script>

<style scoped>
.process-list {
  height: 100%;
}

/* 流程基本信息弹窗内容较密，适当增加左右内边距，避免表单贴边。 */
:global(.process-basic-dialog .el-dialog__body) {
  padding: 20px 24px;
}

.table-toolbar {
  display: flex;
  justify-content: flex-end;
  align-items: center;
  gap: 8px;
  margin-bottom: 12px;
}

.more-action-info {
  color: var(--el-color-info);
}

.more-action-danger {
  color: var(--el-color-danger);
}

.field-help {
  margin-top: 4px;
  color: #909399;
  font-size: 12px;
  line-height: 1.5;
}

.bpmn-preview {
  margin-top: 20px;
}

.preview-title {
  font-weight: bold;
  margin-bottom: 10px;
}

.bpmn-container {
  height: 400px;
  background: #f5f5f5;
  border: 1px solid #dcdfe6;
}

.empty-actions {
  padding: 40px 0;
}

code {
  background-color: #f5f5f5;
  padding: 2px 6px;
  border-radius: 3px;
  font-size: 12px;
  font-family: monospace;
}

.publish-tip {
  margin-left: 10px;
  color: #909399;
  font-size: 12px;
}

.process-publish-preview {
  min-height: 52px;
  margin-bottom: 18px;
}

.publish-impact {
  margin-top: 12px;
}

.publish-issues {
  display: grid;
  gap: 8px;
  max-height: 180px;
  margin-top: 12px;
  overflow: auto;
}

.publish-issue {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  color: #606266;
  line-height: 1.5;
}

.search-form {
  margin-bottom: 18px;
}

.pagination {
  margin-top: 18px;
  justify-content: flex-end;
}
</style>
