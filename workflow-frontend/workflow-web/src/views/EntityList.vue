<template>
  <div class="entity-list">
    <el-card>
      <!-- 查询条件 -->
      <el-form :model="queryParams" inline class="search-form">
        <el-form-item label="实体名称">
          <el-input v-model="queryParams.keyword" placeholder="名称/编码" clearable @keyup.enter="handleSearch" />
        </el-form-item>
        <el-form-item label="状态">
          <el-select v-model="queryParams.status" placeholder="全部状态" clearable style="width: 120px">
            <el-option label="草稿" value="DRAFT" />
            <el-option label="已发布" value="PUBLISHED" />
            <el-option label="已禁用" value="DISABLED" />
          </el-select>
        </el-form-item>
        <el-form-item label="实体类型">
          <el-select v-model="queryParams.lifecycleMode" placeholder="全部" clearable style="width: 150px">
            <el-option label="独立业务实体" value="STANDALONE" />
            <el-option label="流程实体" value="WORKFLOW" />
          </el-select>
        </el-form-item>
        <el-form-item label="存储类型">
          <el-select v-model="queryParams.storageMode" style="width: 170px">
            <el-option label="业务实体（默认）" value="DYNAMIC" />
            <el-option label="平台结构目录" value="SYSTEM" />
          </el-select>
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
          <el-icon><Plus /></el-icon>新建实体
        </el-button>
      </div>
      <PageState
        v-if="fetchError"
        type="error"
        title="实体列表加载失败"
        :description="fetchError"
        retryable
        @retry="fetchData"
      />
      <PageState
        v-else-if="!loading && entityList.length === 0"
        type="empty"
        title="没有找到实体"
        description="可调整筛选条件，或创建一个新的业务实体。"
      />
      <el-table v-else :data="entityList" v-loading="loading" stripe>
        <el-table-column prop="entityName" label="实体名称" min-width="150" />
        <el-table-column prop="entityCode" label="实体编码" min-width="120" />
        <el-table-column prop="description" label="描述" min-width="200" show-overflow-tooltip />
        <el-table-column prop="lifecycleMode" label="实体类型" width="130">
          <template #default="{ row }">
            <el-tag :type="row.lifecycleMode === 'WORKFLOW' ? 'success' : 'info'">
              {{ row.lifecycleMode === 'WORKFLOW' ? '流程实体' : '独立业务实体' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="storageMode" label="存储类型" width="120">
          <template #default="{ row }">
            <el-tag :type="row.storageMode === 'SYSTEM' ? 'warning' : 'primary'" effect="plain">
              {{ row.storageMode === 'SYSTEM' ? '平台系统表' : '动态业务表' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="processName" label="绑定流程" min-width="150">
          <template #default="{ row }">
            <span v-if="row.lifecycleMode !== 'WORKFLOW'">-</span>
            <span v-else>{{ row.processName || getWorkflowBindingText(row.workflowBindingStatus) }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="status" label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="getStatusType(row.status)">
              {{ getStatusText(row.status) }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" width="330" fixed="right">
          <template #default="{ row }">
            <div class="table-row-actions">
              <el-button link type="primary" @click="handleDesign(row)">
                {{ row.storageMode === 'SYSTEM' ? '查看' : '设计' }}
              </el-button>
              <el-button
                v-if="row.listConfigurable !== false"
                link
                type="primary"
                @click="handleListConfig(row)"
              >
                列表
              </el-button>
              <el-button
                v-if="row.formConfigurable !== false"
                link
                type="primary"
                @click="handleForm(row)"
              >
                表单
              </el-button>
              <template v-if="row.storageMode !== 'SYSTEM'">
                <el-button
                  v-if="row.status !== 'PUBLISHED'"
                  link
                  type="success"
                  @click="handlePublish(row)"
                >
                  发布
                </el-button>
                <el-button v-else link type="success" @click="handleRepublish(row)">
                  重新发布
                </el-button>
                <el-button link type="primary" @click="handleStatusConfig(row)">状态</el-button>
                <el-button link type="primary" @click="handleCodeRuleConfig(row)">编码</el-button>
                <!-- 次要操作按实体类型和绑定状态显示，收起后仍沿用原有业务入口。 -->
                <el-dropdown trigger="click" placement="bottom-end">
                  <el-button link type="primary" aria-label="更多实体操作" title="更多实体操作">
                    <el-icon><MoreFilled /></el-icon>
                  </el-button>
                  <template #dropdown>
                    <el-dropdown-menu>
                      <el-dropdown-item
                        v-if="row.lifecycleMode === 'STANDALONE'"
                        @click="handleUpgradeWorkflow(row)"
                      >
                        <span class="more-action-primary">升级</span>
                      </el-dropdown-item>
                      <el-dropdown-item
                        v-if="row.lifecycleMode === 'WORKFLOW'"
                        @click="handleBindWorkflow(row)"
                      >
                        <span class="more-action-primary">{{ row.processDefinitionId ? '换绑' : '绑定' }}</span>
                      </el-dropdown-item>
                      <el-dropdown-item
                        v-if="row.lifecycleMode === 'WORKFLOW' && row.processDefinitionId"
                        @click="handleUnbindWorkflow(row)"
                      >
                        <span class="more-action-warning">解绑</span>
                      </el-dropdown-item>
                      <el-dropdown-item @click="handleViewHistory(row)">
                        <span class="more-action-info">历史</span>
                      </el-dropdown-item>
                      <el-dropdown-item divided @click="handleDelete(row)">
                        <span class="more-action-danger">删除</span>
                      </el-dropdown-item>
                    </el-dropdown-menu>
                  </template>
                </el-dropdown>
              </template>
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
    <EntityCodeRuleDialog
      v-if="codeRuleEntity"
      :key="codeRuleEntity.entityCode"
      :entity="codeRuleEntity"
      @close="codeRuleEntity = null"
    />
    <!-- 新建/编辑对话框 -->
    <el-dialog v-model="dialogVisible" :title="dialogTitle" width="500px">
      <el-form ref="formRef" :model="formData" :rules="formRules" label-width="100px">
        <el-form-item label="实体名称" prop="entityName">
          <el-input v-model="formData.entityName" placeholder="请输入实体名称" />
        </el-form-item>
        <el-form-item label="实体编码" prop="entityCode">
          <el-input v-model="formData.entityCode" placeholder="请输入实体编码" :disabled="isEdit" />
          <div class="field-help">
            用于数据库表、接口和跨环境迁移；创建后不可修改。建议使用字母开头的英文标识，如 project_request。
          </div>
        </el-form-item>
        <el-form-item label="描述" prop="description">
          <el-input v-model="formData.description" type="textarea" :rows="3" placeholder="请输入描述" />
        </el-form-item>
        <el-form-item label="实体类型" prop="lifecycleMode">
          <el-radio-group v-model="formData.lifecycleMode" class="entity-type-options">
            <el-radio value="STANDALONE" border>
              独立业务实体
              <span class="entity-type-tip">不绑定流程，可作为基础资料或其他流程的数据来源</span>
            </el-radio>
            <el-radio value="WORKFLOW" border>
              流程实体
              <span class="entity-type-tip">支持绑定流程、节点表单和审批操作</span>
            </el-radio>
          </el-radio-group>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="dialogVisible = false">取消</el-button>
        <el-button type="primary" @click="handleSubmit" :loading="submitting">
          {{ isEdit ? '保存基本信息' : '创建实体' }}
        </el-button>
      </template>
    </el-dialog>
    <!-- 绑定流程对话框 -->
    <el-dialog v-model="bindDialogVisible" title="绑定流程" width="680px">
      <el-form label-width="100px">
        <el-form-item label="选择流程">
          <div class="bind-process-picker">
            <el-input
              v-model="processKeyword"
              placeholder="搜索流程名称或编码"
              clearable
              :prefix-icon="Search"
              @input="handleProcessKeywordInput"
            />
            <el-alert
              v-if="processError"
              :title="processError"
              type="error"
              :closable="false"
            />
            <el-table
              v-loading="processLoading"
              :data="processList"
              row-key="id"
              border
              max-height="360"
              :empty-text="processKeyword.trim() ? '未找到匹配的流程' : '暂无可绑定的流程'"
              @row-click="selectBindProcess"
            >
              <el-table-column label="选择" width="64" align="center">
                <template #default="{ row }">
                  <el-radio
                    v-model="selectedProcessId"
                    :value="row.id"
                    :aria-label="`选择流程 ${row.processName || row.processKey || row.id}`"
                    @click.stop
                    @change="selectBindProcess(row)"
                  ><span /></el-radio>
                </template>
              </el-table-column>
              <el-table-column prop="processName" label="流程名称" min-width="180" show-overflow-tooltip />
              <el-table-column prop="processKey" label="流程编码" min-width="160" show-overflow-tooltip />
            </el-table>
            <div class="bind-process-selection" aria-live="polite">
              已选流程：{{ selectedProcessId ? (selectedProcessName || selectedProcessId) : '尚未选择' }}
            </div>
            <el-pagination
              v-model:current-page="processPageNum"
              v-model:page-size="processPageSize"
              :page-sizes="[10, 20, 50]"
              :total="processTotal"
              :disabled="processLoading"
              layout="total, sizes, prev, pager, next"
              small
              @current-change="handleProcessPageChange"
              @size-change="handleProcessSizeChange"
            />
          </div>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="bindDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="handleConfirmBind" :loading="bindLoading">保存绑定</el-button>
      </template>
    </el-dialog>
    <!-- 状态配置对话框 -->
    <el-dialog v-model="statusDialogVisible" title="实体状态配置" width="800px">
      <div class="status-config-header">
        <span>实体：{{ currentEntity?.entityName }}</span>
        <el-button type="primary" size="small" @click="addStatus">
          <el-icon><Plus /></el-icon>添加状态
        </el-button>
      </div>
      <el-table 
        :data="statusList" 
        border 
        size="small"
        row-key="id"
        class="status-drag-table"
      >
        <el-table-column type="index" width="50" />
        <el-table-column label="拖拽排序" width="80" align="center">
          <template #default>
            <el-icon class="drag-handle"><Rank /></el-icon>
          </template>
        </el-table-column>
        <el-table-column label="状态分类" width="150">
          <template #default="{ row }">
            <el-select v-model="row.statusCategory" placeholder="选择分类" size="small">
              <el-option label="初始" value="NEW" />
              <el-option label="处理中" value="PROCESSING" />
              <el-option label="已完成" value="COMPLETED" />
              <el-option label="已终止" value="TERMINATED" :disabled="statusList.some(item => item !== row && item.statusCategory === 'TERMINATED')" />
              <el-option label="已撤回" value="WITHDRAWN" :disabled="statusList.some(item => item !== row && item.statusCategory === 'WITHDRAWN')" />
            </el-select>
          </template>
        </el-table-column>
        <el-table-column label="状态编码" width="120">
          <template #default="{ row }">
            <el-input v-model="row.statusCode" placeholder="如：PENDING" size="small" />
          </template>
        </el-table-column>
        <el-table-column label="状态名称" width="120">
          <template #default="{ row }">
            <el-input v-model="row.statusName" placeholder="如：审批中" size="small" />
          </template>
        </el-table-column>
        <el-table-column label="说明" min-width="200">
          <template #default="{ row }">
            <el-input v-model="row.description" placeholder="状态说明" size="small" />
          </template>
        </el-table-column>
        <el-table-column label="操作" width="80" fixed="right">
          <template #default="{ $index }">
            <el-button link type="danger" size="small" @click="removeStatus($index)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
      <template #footer>
        <el-button @click="statusDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="saveStatusConfig" :loading="statusLoading">保存</el-button>
      </template>
    </el-dialog>
    <!-- 版本历史对话框 -->
    <el-dialog
      v-model="historyDialogVisible"
      title="版本历史"
      width="75%"
      top="3vh"
      class="entity-history-dialog"
      @closed="resetHistoryPagination"
    >
      <div class="entity-history-layout">
        <div class="version-header">
          <span>实体：{{ currentEntity?.entityName }} ({{ currentEntity?.entityCode }})</span>
          <el-tag v-if="currentEntity?.status === 'PUBLISHED'" type="success">已发布</el-tag>
          <el-tag v-else type="info">草稿</el-tag>
        </div>
        <div
          ref="historyScrollRef"
          class="version-history-scroll"
          @scroll.passive="handleHistoryScroll"
        >
          <el-timeline>
            <el-timeline-item
              v-for="(item, index) in versionHistoryList"
              :key="item.id"
              :type="index === 0 ? 'primary' : ''"
              :color="index === 0 ? '#409EFF' : ''"
              :timestamp="formatDate(item.publishedAt)"
            >
              <div class="version-item" :class="{ 'version-clickable': hasPreviousVersion(item) }" @click="viewVersionDiff(item)">
                <div class="version-title">
                  <span class="version-number">V{{ item.version }}</span>
                  <el-tag size="small" :type="item.publishType === 'CREATE' ? 'success' : 'warning'" class="version-type">
                    {{ item.publishType === 'CREATE' ? '首次发布' : '结构变更' }}
                  </el-tag>
                </div>
                <div class="version-desc">{{ item.versionDescription }}</div>
                <div class="version-meta">
                  <span v-if="item.publishedByName">发布人：{{ item.publishedByName }}</span>
                  <span v-else-if="item.publishedBy">发布人：{{ item.publishedBy }}</span>
                  <span v-if="item.changesDescription" class="changes-desc">变更：{{ item.changesDescription }}</span>
                </div>
                <div v-if="hasPreviousVersion(item)" class="version-tip">
                  <el-link type="primary" :underline="false" @click.stop="viewVersionDiff(item)">
                    <el-icon><View /></el-icon> 点击查看与上一版本的差异
                  </el-link>
                </div>
                <div v-if="item.fields && item.fields.length > 0" class="version-fields">
                  <el-collapse>
                    <el-collapse-item title="查看字段详情" name="1">
                      <el-table :data="item.fields" size="small" border>
                        <el-table-column prop="fieldCode" label="字段编码" width="120" />
                        <el-table-column prop="fieldName" label="字段名称" width="120" />
                        <el-table-column prop="fieldType" label="字段类型" width="100" />
                        <el-table-column label="数据库类型" width="120">
                          <template #default="{ row }">
                            {{ formatDbType(row) }}
                          </template>
                        </el-table-column>
                        <el-table-column prop="isRequired" label="必填" width="60">
                          <template #default="{ row }">
                            <el-tag v-if="row.isRequired" type="danger" size="small">是</el-tag>
                            <span v-else>-</span>
                          </template>
                        </el-table-column>
                        <el-table-column prop="isSystem" label="系统" width="60">
                          <template #default="{ row }">
                            <el-tag v-if="row.isSystem" type="info" size="small">是</el-tag>
                            <span v-else>-</span>
                          </template>
                        </el-table-column>
                      </el-table>
                    </el-collapse-item>
                  </el-collapse>
                </div>
              </div>
            </el-timeline-item>
          </el-timeline>
          <div v-if="historyLoading" class="history-load-more">正在加载...</div>
        </div>
      </div>
      <template #footer>
        <el-button @click="historyDialogVisible = false">关闭</el-button>
      </template>
    </el-dialog>
    <!-- 版本间差异对比对话框 -->
    <el-dialog 
      v-model="versionDiffDialogVisible" 
      title="版本差异对比" 
      width="800px"
    >
      <div v-loading="versionDiffLoading">
        <div v-if="versionDiffData" class="version-diff-content">
          <!-- 版本信息 -->
          <div class="diff-header">
            <div class="version-compare">
              <div class="version-box old">
                <div class="version-label">版本 V{{ versionDiffData.currentVersion }}</div>
                <div class="version-desc">上一版本</div>
              </div>
              <div class="version-arrow">
                <el-icon><ArrowRight /></el-icon>
              </div>
              <div class="version-box new">
                <div class="version-label">版本 V{{ versionDiffData.nextVersion }}</div>
                <div class="version-desc">当前版本</div>
              </div>
            </div>
            <div class="change-summary">
              <el-alert :title="versionDiffData.changeSummary" type="info" :closable="false" />
            </div>
          </div>
          <!-- 新增字段 -->
          <div v-if="versionDiffData.addedFields?.length > 0" class="diff-section">
            <div class="section-title">
              <el-tag type="success">新增</el-tag>
              <span>新增字段（{{ versionDiffData.addedFields.length }}）</span>
            </div>
            <el-table :data="versionDiffData.addedFields" size="small" border>
              <el-table-column prop="fieldCode" label="字段编码" width="120" />
              <el-table-column prop="fieldName" label="字段名称" width="120" />
              <el-table-column prop="fieldType" label="字段类型" width="100" />
              <el-table-column label="数据库类型">
                <template #default="{ row }">
                  {{ formatDbType(row) }}
                </template>
              </el-table-column>
              <el-table-column prop="isRequired" label="必填" width="60">
                <template #default="{ row }">
                  <el-tag v-if="row.isRequired" type="danger" size="small">是</el-tag>
                  <span v-else>-</span>
                </template>
              </el-table-column>
            </el-table>
          </div>
          <!-- 修改字段 -->
          <div v-if="versionDiffData.modifiedFields?.length > 0" class="diff-section">
            <div class="section-title">
              <el-tag type="warning">修改</el-tag>
              <span>修改字段（{{ versionDiffData.modifiedFields.length }}）</span>
            </div>
            <el-table :data="versionDiffData.modifiedFields" size="small" border>
              <el-table-column prop="fieldCode" label="字段编码" width="120" />
              <el-table-column prop="fieldName" label="字段名称" width="120" />
              <el-table-column prop="changeDescription" label="变更内容" min-width="200" />
            </el-table>
          </div>
          <!-- 删除字段 -->
          <div v-if="versionDiffData.removedFields?.length > 0" class="diff-section">
            <div class="section-title">
              <el-tag type="danger">删除</el-tag>
              <span>删除字段（{{ versionDiffData.removedFields.length }}）</span>
            </div>
            <el-table :data="versionDiffData.removedFields" size="small" border>
              <el-table-column prop="fieldCode" label="字段编码" width="120" />
              <el-table-column prop="fieldName" label="字段名称" />
            </el-table>
          </div>
          <!-- 无变更字段 -->
          <div v-if="versionDiffData.unchangedFields?.length > 0" class="diff-section">
            <el-collapse>
              <el-collapse-item :title="`无变更字段（${versionDiffData.unchangedFields.length}）`" name="1">
                <el-table :data="versionDiffData.unchangedFields" size="small" border>
                  <el-table-column prop="fieldCode" label="字段编码" width="120" />
                  <el-table-column prop="fieldName" label="字段名称" />
                </el-table>
              </el-collapse-item>
            </el-collapse>
          </div>
        </div>
      </div>
      <template #footer>
        <el-button @click="versionDiffDialogVisible = false">关闭</el-button>
      </template>
    </el-dialog>
    <!-- 发布差异预览对话框 -->
    <el-dialog 
      v-model="publishDiffDialogVisible" 
      :title="publishDiffData?.isFirstPublish ? '发布预览 - 首次发布' : '发布预览 - 版本升级'" 
      width="800px"
    >
      <div v-loading="publishDiffLoading">
        <div v-if="publishDiffData" class="publish-diff-content">
          <!-- 版本信息 -->
          <div class="diff-header">
            <div class="version-compare">
              <div class="version-box old">
                <div class="version-label">当前版本</div>
                <div class="version-value">V{{ publishDiffData.currentVersion || 0 }}</div>
              </div>
              <div class="version-arrow">
                <el-icon><ArrowRight /></el-icon>
              </div>
              <div class="version-box new">
                <div class="version-label">即将发布</div>
                <div class="version-value">V{{ publishDiffData.nextVersion }}</div>
              </div>
            </div>
            <div class="change-summary">
              <el-alert :title="publishDiffData.changeSummary" type="info" :closable="false" />
            </div>
          </div>
          <!-- 新增字段 -->
          <div v-if="publishDiffData.addedFields?.length > 0" class="diff-section">
            <div class="section-title">
              <el-tag type="success">新增</el-tag>
              <span>新增字段（{{ publishDiffData.addedFields.length }}）</span>
            </div>
            <el-table :data="publishDiffData.addedFields" size="small" border>
              <el-table-column prop="fieldCode" label="字段编码" width="120" />
              <el-table-column prop="fieldName" label="字段名称" width="120" />
              <el-table-column prop="fieldType" label="字段类型" width="100" />
              <el-table-column label="数据库类型">
                <template #default="{ row }">
                  {{ formatDbType(row) }}
                </template>
              </el-table-column>
              <el-table-column prop="dbColumnName" label="数据库列名" width="150" />
              <el-table-column prop="isRequired" label="必填" width="60">
                <template #default="{ row }">
                  <el-tag v-if="row.isRequired" type="danger" size="small">是</el-tag>
                  <span v-else>-</span>
                </template>
              </el-table-column>
            </el-table>
          </div>
          <!-- 修改字段 -->
          <div v-if="publishDiffData.modifiedFields?.length > 0" class="diff-section">
            <div class="section-title">
              <el-tag type="warning">修改</el-tag>
              <span>修改字段（{{ publishDiffData.modifiedFields.length }}）</span>
            </div>
            <el-table :data="publishDiffData.modifiedFields" size="small" border>
              <el-table-column prop="fieldCode" label="字段编码" width="120" />
              <el-table-column prop="fieldName" label="字段名称" width="120" />
              <el-table-column prop="changeDescription" label="变更内容" min-width="200" />
            </el-table>
          </div>
          <!-- 无变更字段 -->
          <div v-if="publishDiffData.unchangedFields?.length > 0" class="diff-section">
            <el-collapse>
              <el-collapse-item :title="`无变更字段（${publishDiffData.unchangedFields.length}）`" name="1">
                <el-table :data="publishDiffData.unchangedFields" size="small" border>
                  <el-table-column prop="fieldCode" label="字段编码" width="120" />
                  <el-table-column prop="fieldName" label="字段名称" />
                </el-table>
              </el-collapse-item>
            </el-collapse>
          </div>
          <!-- DDL预览 -->
          <div v-if="publishDiffData.pendingDdls?.length > 0" class="diff-section">
            <div class="section-title">
              <el-tag type="info">DDL</el-tag>
              <span>即将执行的SQL</span>
            </div>
            <div class="ddl-preview">
              <pre v-for="(ddl, index) in publishDiffData.pendingDdls" :key="index">{{ ddl }}</pre>
            </div>
          </div>
          <div v-if="publishDiffData.schemaOperation" class="schema-operation-panel">
            <div class="section-title">
              <el-tag :type="schemaRiskTag(publishDiffData.schemaOperation.riskLevel)">
                {{ publishDiffData.schemaOperation.riskLevel }} 风险
              </el-tag>
              <span>物理结构发布检查</span>
              <el-tag type="info" effect="plain">
                {{ schemaStatusText(publishDiffData.schemaOperation.status) }}
              </el-tag>
            </div>
            <el-descriptions :column="2" size="small" border>
              <el-descriptions-item label="预估行数">
                {{ Number(publishDiffData.schemaOperation.estimatedRows || 0).toLocaleString() }}
              </el-descriptions-item>
              <el-descriptions-item label="锁表风险">
                {{ publishDiffData.schemaOperation.lockRisk }}
              </el-descriptions-item>
              <el-descriptions-item label="风险原因" :span="2">
                {{ publishDiffData.schemaOperation.riskReason }}
              </el-descriptions-item>
              <el-descriptions-item label="建议窗口" :span="2">
                {{ publishDiffData.schemaOperation.releaseWindow }}
              </el-descriptions-item>
              <el-descriptions-item label="目标指纹" :span="2">
                <code>{{ publishDiffData.schemaOperation.targetFingerprint }}</code>
              </el-descriptions-item>
            </el-descriptions>
            <el-alert
              v-if="publishDiffData.schemaOperation.drift?.length"
              type="warning"
              :closable="false"
              title="检测到元数据与当前物理表存在差异；下列差异必须由本次计划消除"
              class="schema-operation-alert"
            >
              <ul class="schema-operation-list">
                <li v-for="item in publishDiffData.schemaOperation.drift" :key="item">{{ item }}</li>
              </ul>
            </el-alert>
            <el-alert
              v-if="publishDiffData.schemaOperation.uniqueConflicts?.length"
              type="error"
              :closable="false"
              title="唯一约束扫描失败，请先清理重复数据"
              class="schema-operation-alert"
            >
              <ul class="schema-operation-list">
                <li v-for="item in publishDiffData.schemaOperation.uniqueConflicts" :key="item">{{ item }}</li>
              </ul>
            </el-alert>
            <div v-if="publishDiffData.schemaOperation.status === 'DDL_FAILED'" class="schema-operation-actions">
              <span>{{ publishDiffData.schemaOperation.errorMessage || '上次 DDL 执行失败' }}</span>
              <el-button type="warning" plain :loading="schemaRetryLoading" @click="retrySchemaOperation">
                恢复为待重试
              </el-button>
            </div>
          </div>
          <el-divider>发布与迁移</el-divider>
          <el-form :model="publishMigrationForm" label-width="110px">
            <el-form-item label="发布说明">
              <el-input
                v-model="publishMigrationForm.versionDescription"
                type="textarea"
                :rows="2"
                placeholder="说明本次实体、表单或列表配置变更"
              />
            </el-form-item>
            <el-form-item label="待导出清单">
              <el-switch v-model="publishMigrationForm.markForExport" />
              <span class="publish-migration-tip">发布后生成不可变迁移快照</span>
            </el-form-item>
            <el-form-item v-if="publishMigrationForm.markForExport" label="迁移标记">
              <el-input v-model="publishMigrationForm.migrationTag" placeholder="如 REL-20260716-001" />
            </el-form-item>
            <el-form-item
              v-if="publishDiffData.schemaOperation?.riskLevel === 'HIGH'"
              label="高风险确认"
            >
              <el-checkbox v-model="publishMigrationForm.confirmHighRiskSchemaChange">
                我已核对 DDL、影响行数、锁表风险和发布窗口，并确认继续
              </el-checkbox>
            </el-form-item>
          </el-form>
        </div>
      </div>
      <template #footer>
        <el-button @click="publishDiffDialogVisible = false">取消</el-button>
        <el-button
          type="primary"
          @click="confirmPublish"
          :loading="publishDiffLoading"
          :disabled="publishDiffData?.schemaOperation?.uniqueConflicts?.length > 0"
        >
          {{ publishDiffData?.isFirstPublish ? '确认发布' : '确认重新发布' }}
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>
<script setup>
import { showRequestError } from '@/shared/request'

import { useEntityPublication } from './entity-list/useEntityPublication.js'

import { ref, onMounted, onBeforeUnmount, nextTick } from 'vue'
import { useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Plus, Rank, View, ArrowRight, ArrowDown, Search, MoreFilled } from '@element-plus/icons-vue'
import { entityApi } from '@/api/entity'
import { entityListConfigApi } from '@/api/entityListConfig'
import { entityPublishHistoryApi } from '@/api/entityPublishHistory'
import { entityVersionDiffApi } from '@/api/entityVersionDiff'

import { processApi } from '@/api/process'
import { getEntityStatusList, saveEntityStatusList } from '@/api/entityStatus'

import {
  hasPreviousEntityVersion,
  isEntityHistoryNearBottom,
  mergeEntityHistoryPage
} from '@/shared/entity-history-pagination'
import Sortable from 'sortablejs'
import PageState from '@/components/PageState.vue'
import EntityCodeRuleDialog from '@/views/entity/components/EntityCodeRuleDialog.vue'
const router = useRouter()
const loading = ref(false)
const fetchError = ref('')
const entityList = ref([])
const total = ref(0)
const queryParams = ref({
  keyword: '',
  status: '',
  lifecycleMode: '',
  storageMode: 'DYNAMIC',
  pageNum: 1,
  pageSize: 10
})
const processList = ref([])
const processTotal = ref(0)
const processPageNum = ref(1)
const processPageSize = ref(10)
const processKeyword = ref('')
const processLoading = ref(false)
const processError = ref('')
const selectedProcessName = ref('')
let processSearchTimer = null
let processRequestGeneration = 0
const dialogVisible = ref(false)
const bindDialogVisible = ref(false)
const dialogTitle = ref('')
const isEdit = ref(false)
const submitting = ref(false)
const bindLoading = ref(false)
const selectedProcessId = ref('')
const currentEntity = ref(null)
const codeRuleEntity = ref(null)

/** 打开当前业务实体的编码配置；独立弹窗实例避免取消后将草稿带到其他实体。 */
const handleCodeRuleConfig = (row) => {
  if (row.storageMode === 'SYSTEM') return
  if (!row.entityCode) {
    ElMessage.warning('实体编码不能为空')
    return
  }
  codeRuleEntity.value = { entityCode: row.entityCode, entityName: row.entityName }
}
const formRef = ref()
const formData = ref({
  entityName: '',
  entityCode: '',
  description: '',
  lifecycleMode: 'STANDALONE'
})
const formRules = {
  entityName: [{ required: true, message: '请输入实体名称', trigger: 'blur' }],
  entityCode: [
    { required: true, message: '请输入实体编码', trigger: 'blur' },
    { pattern: /^[a-zA-Z][a-zA-Z0-9_]*$/, message: '必须以字母开头，只能包含字母、数字、下划线', trigger: 'blur' }
  ],
  lifecycleMode: [{ required: true, message: '请选择实体类型', trigger: 'change' }]
}
const fetchData = async () => {
  loading.value = true
  fetchError.value = ''
  try {
    const params = { ...queryParams.value }
    if (!params.lifecycleMode) delete params.lifecycleMode
    if (!params.storageMode) delete params.storageMode
    if (!params.status) delete params.status
    const res = await entityApi.getList(params)
    entityList.value = res.records || []
    total.value = res.total || 0
  } catch (error) {
    console.error(error)
    fetchError.value = error?.message || '无法读取实体目录，请检查网络后重试'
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
    lifecycleMode: '',
    storageMode: 'DYNAMIC',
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
// 绑定流程候选改为服务端关键字过滤与分页，避免一次性拉取全部可绑定流程。
const fetchProcessList = async (currentProcessId = null) => {
  const generation = ++processRequestGeneration
  processLoading.value = true
  processError.value = ''
  try {
    const res = await processApi.getBindableList(currentProcessId, {
      keyword: processKeyword.value.trim() || undefined,
      pageNum: processPageNum.value,
      pageSize: processPageSize.value,
      // 失败只展示弹窗内错误条，不再叠加全局 toast。
      silentError: true
    })
    if (generation !== processRequestGeneration) return
    const records = Array.isArray(res) ? res : (res?.records || [])
    processList.value = records
    processTotal.value = Number(Array.isArray(res) ? records.length : res?.total ?? records.length) || 0
    const current = records.find(item => item.id === selectedProcessId.value)
    if (current) selectedProcessName.value = current.processName || current.processKey || ''
  } catch (error) {
    if (generation !== processRequestGeneration) return
    processList.value = []
    processTotal.value = 0
    console.error(error)
    processError.value = error?.message || '获取流程列表失败'
  } finally {
    if (generation === processRequestGeneration) processLoading.value = false
  }
}
const handleProcessKeywordInput = () => {
  processPageNum.value = 1
  if (processSearchTimer) clearTimeout(processSearchTimer)
  processSearchTimer = setTimeout(() => {
    processSearchTimer = null
    fetchProcessList(currentEntity.value?.processDefinitionId || null)
  }, 250)
}
const handleProcessPageChange = (page) => {
  processPageNum.value = page
  fetchProcessList(currentEntity.value?.processDefinitionId || null)
}
const handleProcessSizeChange = (size) => {
  processPageSize.value = size
  processPageNum.value = 1
  fetchProcessList(currentEntity.value?.processDefinitionId || null)
}
const selectBindProcess = (row) => {
  selectedProcessId.value = row.id
  selectedProcessName.value = row.processName || row.processKey || ''
}
const getStatusType = (status) => {
  const types = { 'DRAFT': 'info', 'PUBLISHED': 'success', 'DISABLED': 'danger' }
  return types[status] || 'info'
}
const getStatusText = (status) => {
  const texts = { 'DRAFT': '草稿', 'PUBLISHED': '已发布', 'DISABLED': '已禁用' }
  return texts[status] || status
}
const getWorkflowBindingText = (status) => {
  const texts = {
    UNBOUND: '未绑定流程',
    DRAFT: '流程未发布',
    ACTIVE: '流程可用',
    DISABLED: '流程已禁用',
    MISSING: '流程不存在'
  }
  return texts[status] || '-'
}
const handleCreate = () => {
  isEdit.value = false
  dialogTitle.value = '新建实体'
  formData.value = {
    entityName: '',
    entityCode: '',
    description: '',
    lifecycleMode: 'STANDALONE'
  }
  dialogVisible.value = true
}
const handleSubmit = async () => {
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) return
  submitting.value = true
  try {
    if (isEdit.value) {
      await entityApi.update(formData.value.id, formData.value)
      ElMessage.success('更新成功')
    } else {
      await entityApi.create(formData.value)
      ElMessage.success('创建成功')
    }
    dialogVisible.value = false
    fetchData()
  } catch (error) {
    console.error(error)
  } finally {
    submitting.value = false
  }
}
const handleDesign = (row) => {
  router.push(`/entity/design/${row.id}`)
}
const handleListConfig = (row) => {
  router.push(`/entity-list-config/${row.id}`)
}
const handleForm = (row) => {
  // 跳转到实体表单列表页面
  router.push(`/entity-form/list-by-entity/${row.id}`)
}
const handleData = async (row) => {
  try {
    const configs = await entityListConfigApi.getByEntityId(row.id)
    const available = (configs || []).filter(item => item?.listKey)
    const target = available.find(item => item.isDefault) || available[0]
    if (!target) {
      await ElMessageBox.confirm(
        `实体「${row.entityName}」还没有可用列表。是否前往列表配置？`,
        '尚未配置业务列表',
        {
          type: 'info',
          confirmButtonText: '配置列表',
          cancelButtonText: '取消'
        }
      )
      return handleListConfig(row)
    }
    router.push({
      name: 'EntityListRuntime',
      params: { entityCode: row.entityCode, listKey: target.listKey }
    })
  } catch (error) {
    if (error !== 'cancel') {
      showRequestError(error, error?.message || '打开业务数据失败')
    }
  }
}
const handleBindWorkflow = (row) => {
  currentEntity.value = row
  // 如果已绑定流程，默认显示当前绑定的流程ID
  selectedProcessId.value = row.processDefinitionId || ''
  selectedProcessName.value = row.processDefinitionId ? (row.processName || '') : ''
  processKeyword.value = ''
  processPageNum.value = 1
  processPageSize.value = 10
  processError.value = ''
  processList.value = []
  processTotal.value = 0
  // 获取可绑定的流程列表，包括当前已绑定的
  fetchProcessList(row.processDefinitionId)
  bindDialogVisible.value = true
}
const handleUpgradeWorkflow = async (row) => {
  try {
    await ElMessageBox.confirm(
      '升级后该实体将永久成为流程实体，不能再降级。现有数据不会自动发起流程，是否继续？',
      '升级为流程实体',
      { type: 'warning', confirmButtonText: '确认升级' }
    )
    await entityApi.updateLifecycleMode(row.id, 'WORKFLOW')
    ElMessage.success('已升级为流程实体，请继续绑定流程')
    await fetchData()
    const updated = entityList.value.find(item => item.id === row.id) || { ...row, lifecycleMode: 'WORKFLOW' }
    handleBindWorkflow(updated)
  } catch (error) {
    if (error !== 'cancel') {
      console.error(error)
    }
  }
}
const handleUnbindWorkflow = async (row) => {
  try {
    await ElMessageBox.confirm(
      '解除后实体仍保持流程实体，但在重新绑定并发布流程前不能发起。存在流程实例时后端会拒绝该操作。',
      '解除流程绑定',
      { type: 'warning' }
    )
    await entityApi.unbindWorkflow(row.id)
    ElMessage.success('流程绑定已解除')
    fetchData()
  } catch (error) {
    if (error !== 'cancel') {
      console.error(error)
    }
  }
}
const handleConfirmBind = async () => {
  if (!selectedProcessId.value) {
    ElMessage.warning('请选择流程')
    return
  }
  if (!currentEntity.value) {
    ElMessage.warning('实体信息丢失，请重新打开对话框')
    return
  }
  // 如果没有变化，直接关闭
  if (selectedProcessId.value === currentEntity.value.processDefinitionId) {
    bindDialogVisible.value = false
    return
  }
  bindLoading.value = true
  try {
    await entityApi.bindWorkflow(currentEntity.value.id, selectedProcessId.value)
    ElMessage.success('绑定成功')
    bindDialogVisible.value = false
    fetchData()
  } catch (error) {
    console.error(error)
    // 显示后端返回的错误信息
    if (error.response?.data?.message) {
      showRequestError(error, error.response.data.message)
    } else if (error.message) {
      showRequestError(error, error.message)
    }
  } finally {
    bindLoading.value = false
  }
}
// ========== 状态配置相关 ==========
const statusDialogVisible = ref(false)
const statusLoading = ref(false)
const statusList = ref([])
// ========== 版本历史相关 ==========
const historyDialogVisible = ref(false)
const versionHistoryList = ref([])
const historyScrollRef = ref(null)
const historyLoading = ref(false)
const historyOpening = ref(false)
const historyPageNum = ref(1)
const historyPageSize = 5
const historyTotal = ref(0)
const historyHasMore = ref(false)
let historyRequestGeneration = 0
const versionDiffDialogVisible = ref(false)
const versionDiffLoading = ref(false)
const versionDiffData = ref(null)


// 格式化日期
const formatDate = (dateStr) => {
  if (!dateStr) return '-'
  const date = new Date(dateStr)
  return date.toLocaleString('zh-CN', {
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
    second: '2-digit'
  })
}
// 发布 DDL 由字段类型和尺寸生成；业务字段不能直接展示可能过期的 dbType 元数据。
const formatDbType = (field) => {
  // 存量系统 status 元数据仍可能记录 varchar(20)，物理主表基线固定为 varchar(50)。
  if (field.isSystem && field.fieldCode === 'status') return 'varchar(50)'
  if (field.isSystem && field.dbType) return field.dbType
  switch (field.fieldType) {
    case 'STRING':
    case 'SELECT':
    case 'RADIO':
    case 'USER':
    case 'DEPT':
    case 'REFERENCE':
      return `varchar(${field.fieldLength ?? 200})`
    case 'TEXT':
    case 'RICH_TEXT':
      return 'text'
    case 'INTEGER':
      return 'int'
    case 'LONG':
      return 'bigint'
    case 'DECIMAL':
      return `decimal(${field.fieldLength ?? 18},${field.fieldPrecision ?? 2})`
    case 'DATE':
      return 'date'
    case 'DATETIME':
      return 'datetime'
    case 'BOOLEAN':
      return 'tinyint(1)'
    case 'MULTI_SELECT':
    case 'CHECKBOX':
      return 'varchar(500)'
    case 'FILE':
    case 'IMAGE':
      return 'text'
    case 'MULTI_REFERENCE':
      return 'longtext'
    default:
      return field.dbType || 'varchar(255)'
  }
}


// 关闭或切换实体时清空分页状态，避免上一实体的历史短暂残留。
const {
  publishDiffDialogVisible,
  publishDiffLoading,
  publishDiffData,
  schemaRetryLoading,
  publishMigrationForm,
  schemaRiskTag,
  schemaStatusText,
  handlePublish,
  handleRepublish,
  confirmPublish,
  retrySchemaOperation
} = useEntityPublication({ fetchData })

const resetHistoryPagination = () => {
  // 递增代次使关闭弹窗或切换实体前发出的请求失效，避免迟到响应污染新实体。
  historyRequestGeneration += 1
  versionHistoryList.value = []
  historyPageNum.value = 1
  historyTotal.value = 0
  historyHasMore.value = false
  historyLoading.value = false
}

/**
 * 加载下一页发布历史。首屏在弹窗显示前完成，后续页由滚动触底触发。
 *
 * @param {boolean} reset 是否从第一页重新加载
 */
const loadHistoryPage = async (reset = false) => {
  if (!currentEntity.value || historyLoading.value) return
  if (!reset && !historyHasMore.value) return
  const entityId = currentEntity.value.id
  const requestGeneration = historyRequestGeneration
  historyLoading.value = true
  const pageNum = reset ? 1 : historyPageNum.value
  try {
    const page = await entityPublishHistoryApi.getVersionHistoryPage(
      entityId,
      { pageNum, pageSize: historyPageSize }
    )
    if (
      requestGeneration !== historyRequestGeneration
      || currentEntity.value?.id !== entityId
    ) {
      return
    }
    const records = Array.isArray(page?.records) ? page.records : []
    versionHistoryList.value = mergeEntityHistoryPage(
      versionHistoryList.value,
      records,
      reset
    )
    historyTotal.value = Number(page?.total || 0)
    historyPageNum.value = pageNum + 1
    historyHasMore.value = versionHistoryList.value.length < historyTotal.value
  } finally {
    if (requestGeneration === historyRequestGeneration) {
      historyLoading.value = false
    }
  }
}

// 与实体数据新增一致：先完成首屏初始化，再显示固定位置的弹窗。
const handleViewHistory = async (row) => {
  if (historyOpening.value) return
  historyOpening.value = true
  currentEntity.value = row
  resetHistoryPagination()
  try {
    await loadHistoryPage(true)
    historyDialogVisible.value = true
    await nextTick()
    if (historyScrollRef.value) {
      historyScrollRef.value.scrollTop = 0
    }
  } catch (error) {
    console.error('加载版本历史失败:', error)
    showRequestError(error, '加载版本历史失败')
    resetHistoryPagination()
  } finally {
    historyOpening.value = false
  }
}

// 预留少量阈值，避免高分屏下必须精确滚到最后一个像素才触发。
const handleHistoryScroll = (event) => {
  const target = event.currentTarget
  if (!target || historyLoading.value || !historyHasMore.value) return
  if (isEntityHistoryNearBottom(target)) {
    loadHistoryPage().catch((error) => {
      console.error('加载更多版本历史失败:', error)
      ElMessage.error('加载更多版本历史失败')
    })
  }
}

const hasPreviousVersion = hasPreviousEntityVersion

// 查看版本与上一版本的差异
const viewVersionDiff = async (item) => {
  if (!hasPreviousVersion(item)) {
    // V1 是第一个版本，没有上一个版本可比较。
    ElMessage.info('这是第一个版本，无上一版本可比较')
    return
  }
  versionDiffLoading.value = true
  versionDiffDialogVisible.value = true
  try {
    const diff = await entityVersionDiffApi.compareVersions(
      currentEntity.value.id,
      item.version - 1,
      item.version
    )
    versionDiffData.value = diff
  } catch (error) {
    console.error('获取版本差异失败:', error)
    showRequestError(error, '获取版本差异失败')
  } finally {
    versionDiffLoading.value = false
  }
}
const handleStatusConfig = async (row) => {
  currentEntity.value = row
  statusDialogVisible.value = true
  try {
    const res = await getEntityStatusList(row.entityCode)
    statusList.value = res || []
    // 如果没有配置，添加默认状态
    if (statusList.value.length === 0) {
      statusList.value = row.lifecycleMode === 'WORKFLOW'
        ? [
            { statusCategory: 'NEW', statusCode: 'DRAFT', statusName: '草稿', description: '新建数据' },
            { statusCategory: 'PROCESSING', statusCode: 'PENDING', statusName: '处理中', description: '流程处理中' },
            { statusCategory: 'COMPLETED', statusCode: 'APPROVED', statusName: '已完成', description: '流程已完成' },
            { statusCategory: 'TERMINATED', statusCode: 'TERMINATED', statusName: '已终止', description: '流程已终止' },
            { statusCategory: 'WITHDRAWN', statusCode: 'WITHDRAWN', statusName: '已撤回', description: '发起人撤回流程' }
          ]
        : [
            { statusCategory: 'NEW', statusCode: 'DRAFT', statusName: '草稿', description: '初始业务数据' }
          ]
    }
    // 初始化拖拽排序
    nextTick(() => {
      initSortable()
    })
  } catch (error) {
    console.error('加载状态配置失败:', error)
    showRequestError(error, '加载状态配置失败')
  }
}
// 拖拽排序实例
let sortableInstance = null
// 初始化拖拽排序
const initSortable = () => {
  const tableEl = document.querySelector('.status-drag-table .el-table__body-wrapper tbody')
  if (!tableEl) return
  // 销毁旧实例
  if (sortableInstance) {
    sortableInstance.destroy()
  }
  sortableInstance = new Sortable(tableEl, {
    handle: '.drag-handle',
    animation: 150,
    onEnd: (evt) => {
      const { oldIndex, newIndex } = evt
      if (oldIndex === newIndex) return
      // 重新排序数组
      const item = statusList.value.splice(oldIndex, 1)[0]
      statusList.value.splice(newIndex, 0, item)
      // 更新排序号
      statusList.value.forEach((status, index) => {
        status.sortOrder = index
      })
      console.log('排序更新:', statusList.value)
    }
  })
}
const addStatus = () => {
  statusList.value.push({
    statusCategory: currentEntity.value?.lifecycleMode === 'WORKFLOW' ? 'PROCESSING' : 'NEW',
    statusCode: '',
    statusName: '',
    description: ''
  })
}
const removeStatus = (index) => {
  statusList.value.splice(index, 1)
}
const saveStatusConfig = async () => {
  // 特殊操作按类别选择唯一目标，重复配置会让终止/撤回结果产生歧义。
  for (const category of ['TERMINATED', 'WITHDRAWN']) {
    if (statusList.value.filter(item => item.statusCategory === category).length > 1) {
      ElMessage.warning(`${category === 'TERMINATED' ? '终止' : '撤回'}类状态只能配置一个`)
      return
    }
  }
  // 验证数据
  for (const status of statusList.value) {
    if (!status.statusCode || !status.statusName) {
      ElMessage.warning('请填写完整的状态编码和名称')
      return
    }
  }
  statusLoading.value = true
  try {
    await saveEntityStatusList(currentEntity.value.entityCode, statusList.value)
    ElMessage.success('保存成功')
    statusDialogVisible.value = false
  } catch (error) {
    console.error('保存状态配置失败:', error)
    showRequestError(error, '保存失败')
  } finally {
    statusLoading.value = false
  }
}
const handleDelete = async (row) => {
  try {
    const { value } = await ElMessageBox.prompt(
      `删除前系统会校验表单、列表、流程绑定、实体引用和业务数据。该操作不可恢复；如只需停止使用，请优先禁用。请输入实体名称“${row.entityName}”确认。`,
      '删除实体',
      {
        type: 'warning',
        confirmButtonText: '确认删除',
        cancelButtonText: '取消',
        inputPlaceholder: row.entityName,
        inputValidator: value => value === row.entityName || '输入的实体名称不一致'
      }
    )
    if (value !== row.entityName) return
    await entityApi.delete(row.id)
    ElMessage.success('删除成功')
    fetchData()
  } catch (error) {
    if (error !== 'cancel') {
      console.error(error)
    }
  }
}
onMounted(() => {
  fetchData()
})
onBeforeUnmount(() => {
  if (processSearchTimer) clearTimeout(processSearchTimer)
})
</script>
<style scoped>
.entity-list {
  height: 100%;
}
.table-toolbar {
  display: flex;
  justify-content: flex-end;
  align-items: center;
  gap: 8px;
  margin-bottom: 12px;
}
.more-action-primary {
  color: var(--el-color-primary);
}
.more-action-warning {
  color: var(--el-color-warning);
}
.more-action-info {
  color: var(--el-color-info);
}
.more-action-danger {
  color: var(--el-color-danger);
}
.status-config-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 15px;
  padding: 10px;
  background-color: #f5f7fa;
  border-radius: 4px;
}
.drag-handle {
  cursor: move;
  color: #909399;
  font-size: 16px;
}
.drag-handle:hover {
  color: #409eff;
}
.status-drag-table .sortable-ghost {
  opacity: 0.5;
  background-color: #f5f7fa;
}
/* 版本历史样式 */
:global(.entity-history-dialog) {
  height: 94vh;
  overflow: hidden;
  display: flex;
  flex-direction: column;
}
:global(.entity-history-dialog .el-dialog__body) {
  flex: 1;
  min-height: 0;
  overflow: hidden;
  display: flex;
  flex-direction: column;
}
.entity-history-layout {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
}
.version-history-scroll {
  flex: 1;
  min-height: 0;
  overflow-y: auto;
  padding-right: 4px;
}
.history-load-more {
  padding: 12px 0;
  color: #909399;
  font-size: 13px;
  text-align: center;
}
.version-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 20px;
  padding: 15px;
  background-color: #f5f7fa;
  border-radius: 4px;
  font-weight: bold;
}
.version-item {
  padding: 10px;
  background-color: #fff;
  border-radius: 4px;
  border: 1px solid #e4e7ed;
}
.schema-operation-panel {
  margin-top: 18px;
  padding: 16px;
  border: 1px solid #d6dde8;
  border-left: 4px solid #d78b2d;
  border-radius: 6px;
  background: linear-gradient(135deg, #fffdf8 0%, #f6f9fc 100%);
}
.schema-operation-alert {
  margin-top: 12px;
}
.schema-operation-list {
  margin: 8px 0 0;
  padding-left: 20px;
}
.schema-operation-actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  margin-top: 12px;
  color: #b42318;
}
.version-item.version-clickable {
  cursor: pointer;
  transition: all 0.3s;
}
.version-item.version-clickable:hover {
  border-color: #409eff;
  box-shadow: 0 2px 12px 0 rgba(64, 158, 255, 0.1);
}
.version-tip {
  margin-top: 8px;
  font-size: 12px;
}
.version-diff-content {
  max-height: 500px;
  overflow-y: auto;
}
.version-title {
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 8px;
}
.version-number {
  font-size: 18px;
  font-weight: bold;
  color: #409EFF;
}
.version-type {
  font-size: 12px;
}
.version-desc {
  color: #606266;
  margin-bottom: 8px;
  font-size: 14px;
}
.version-meta {
  font-size: 12px;
  color: #909399;
  display: flex;
  gap: 15px;
  flex-wrap: wrap;
}
.changes-desc {
  color: #E6A23C;
}
.version-fields {
  margin-top: 10px;
}
/* 发布差异预览样式 */
.publish-diff-content {
  max-height: 500px;
  overflow-y: auto;
}
.diff-header {
  margin-bottom: 20px;
  padding: 15px;
  background-color: #f5f7fa;
  border-radius: 4px;
}
.version-compare {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 20px;
  margin-bottom: 15px;
}
.version-box {
  text-align: center;
  padding: 15px 30px;
  border-radius: 8px;
  min-width: 100px;
}
.version-box.old {
  background-color: #f4f4f5;
  border: 2px solid #e4e7ed;
}
.version-box.new {
  background-color: #ecf5ff;
  border: 2px solid #409eff;
}
.version-label {
  font-size: 12px;
  color: #909399;
  margin-bottom: 5px;
}
.version-value {
  font-size: 24px;
  font-weight: bold;
}
.version-box.old .version-value {
  color: #606266;
}
.version-box.new .version-value {
  color: #409eff;
}
.version-arrow {
  font-size: 24px;
  color: #909399;
}
.diff-section {
  margin-bottom: 20px;
}
.section-title {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 10px;
  font-weight: bold;
}
.ddl-preview {
  background-color: #f5f7fa;
  border-radius: 4px;
  padding: 10px;
}
.ddl-preview pre {
  margin: 0;
  padding: 8px;
  background-color: #fff;
  border: 1px solid #e4e7ed;
  border-radius: 4px;
  font-family: 'Courier New', monospace;
  font-size: 12px;
  overflow-x: auto;
  white-space: pre-wrap;
  word-break: break-all;
}
.ddl-preview pre:not(:last-child) {
  margin-bottom: 8px;
}
.search-form {
  margin-bottom: 18px;
}
.pagination {
  margin-top: 18px;
  justify-content: flex-end;
}
.entity-type-options {
  display: grid;
  width: 100%;
  gap: 10px;
}
.entity-type-options :deep(.el-radio) {
  width: 100%;
  height: auto;
  margin-right: 0;
  padding: 12px;
}
.entity-type-tip {
  display: block;
  margin-top: 4px;
  color: #909399;
  font-size: 12px;
  white-space: normal;
}
.field-help {
  margin-top: 4px;
  color: #909399;
  font-size: 12px;
  line-height: 1.5;
}
.bind-process-picker {
  display: flex;
  flex-direction: column;
  gap: 10px;
  width: 100%;
}
.bind-process-selection {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.5;
}
</style>
