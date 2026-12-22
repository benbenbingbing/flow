<template>
  <div class="node-config-panel">
    <div v-if="!element" class="no-selection">
      <el-empty description="请点击流程节点进行配置" />
    </div>

    <div v-if="element" class="config-tabs">
      <div class="config-tab-nav">
        <div class="config-tab-list" role="tablist" aria-label="节点配置分类">
          <button
            type="button"
            role="tab"
            class="config-tab-button"
            :class="{ active: activeTab === 'basic' }"
            :aria-selected="activeTab === 'basic'"
            @click="activeTab = 'basic'"
          >
            常用
          </button>
          <button
            v-if="isCcConfigurable"
            type="button"
            role="tab"
            class="config-tab-button"
            :class="{ active: activeTab === 'advanced' }"
            :aria-selected="activeTab === 'advanced'"
            @click="activeTab = 'advanced'"
          >
            高级
          </button>
          <button
            v-if="isActionConfigurable"
            type="button"
            role="tab"
            class="config-tab-button"
            :class="{ active: activeTab === 'actions' }"
            :aria-selected="activeTab === 'actions'"
            @click="activeTab = 'actions'"
          >
            流程动作
          </button>
        </div>
        <el-popover placement="bottom-end" :trigger="['hover', 'focus']" :width="280">
          <template #reference>
            <el-tag class="config-node-type" :type="getNodeTypeTag(element.type)" tabindex="0">
              {{ getNodeTypeText(element.type) }}
            </el-tag>
          </template>
          <div class="node-type-info">
            <div class="node-type-info__title">{{ nodeTypeDescription.title }}</div>
            <div class="node-type-info__description">{{ nodeTypeDescription.desc }}</div>
            <div class="node-type-info__scene">
              <el-tag size="small" type="warning">场景</el-tag>
              {{ nodeTypeDescription.scene }}
            </div>
          </div>
        </el-popover>
      </div>

      <!-- 切换选中节点时重新应用各分组的默认展开状态。 -->
      <div :key="element.id" class="config-tab-content">
      <!-- ========== 条件配置（顺序流） ========== -->
      <section v-if="isSequenceFlow && activeTab === 'basic'" class="config-section">
        <SettingsSection
          title="流转条件"
          description="设置无条件、条件表达式、业务接口或默认连线"
          default-expanded
          primary
        >
          <el-form :model="conditionForm" label-width="100px" size="small">
          <el-form-item label="条件类型">
            <template #label>
              <ConfigHelpLabel
                label="条件类型"
                help-key="process.sequenceConditionType"
                content="无条件：此连线在任何情况下都会执行。表达式：计算为真时通过，条件组可组合全部满足或任一满足。业务接口：选择已注册的 Java 业务接口，返回 true 时条件命中。默认流：其他条件都不满足时执行，一个网关只能有一条默认流。"
              />
            </template>
            <el-radio-group v-model="conditionForm.type" @change="onConditionTypeChange">
              <el-radio-button value="">无条件</el-radio-button>
              <el-radio-button value="expression">表达式</el-radio-button>
              <el-radio-button value="interface" :disabled="props.element?.businessObject?.sourceRef?.$type === 'bpmn:ParallelGateway'">业务接口</el-radio-button>
              <el-radio-button value="default">默认流</el-radio-button>
            </el-radio-group>
          </el-form-item>
          <el-alert
            v-if="staleConditionConfig"
            title="已保存的条件组尚未参与流程运行"
            type="error"
            :closable="false"
            show-icon
            class="condition-parse-warning"
          >
            网关类型转换后，这条连线保留了旧条件组，但缺少实际执行的条件表达式。
            请重新选择“表达式”，核对完整表达式，然后点击“应用到画布”并保存草稿。
          </el-alert>

          <template v-if="conditionForm.type === 'interface'">
            <el-form-item label="条件接口" required>
              <template #label>
                <ConfigHelpLabel
                  label="条件接口"
                  help-key="process.sequenceConditionProvider"
                />
              </template>
              <ExtensionCapabilityPicker
                v-model="conditionInterfaceForm.providerCode"
                capability-type="FLOW_CONDITION"
                placeholder="搜索并选择业务条件接口"
              />
            </el-form-item>
            <el-form-item label="接口参数">
              <template #label>
                <JsonConfigLabel
                  label="接口参数"
                  help-key="process.sequenceConditionParams"
                />
              </template>
              <el-input
                v-model="conditionInterfaceForm.extraParamsText"
                type="textarea"
                :rows="4"
                placeholder='JSON 对象，例如 {"nodeIds":["Task_Finance","Task_Legal"]}'
              />
            </el-form-item>
            <el-alert
              title="接口返回 true 时条件命中，返回 false 时不走此分支；接口报错会阻止本次提交。"
              type="info"
              :closable="false"
              show-icon
            />
          </template>

          <!-- 表达式编辑器 -->
          <template v-if="conditionForm.type === 'expression'">
            <el-alert
              v-if="conditionParseWarning"
              type="warning"
              :closable="false"
              show-icon
              class="condition-parse-warning"
            >
              <template #title>当前表达式暂时无法转换为可视化条件组</template>
              <div>{{ conditionParseWarning }}</div>
              <el-button type="warning" link @click="resetConditionGroups">清空并改用条件组</el-button>
            </el-alert>

            <div v-else class="condition-group-editor">
              <!-- 仅上游用户任务提供审批选项时才展示 approved，避免出现无法选择值的空下拉框。 -->
              <FlowConditionGroupEditor
                :group="conditionRoot"
                :entity-fields="entityFields"
                enable-selection-routing
                :approval-options="sourceNodeApprovalOptions"
                :include-approval-property="sourceNodeApprovalOptions.length > 0"
                @change="updateCondition"
              />
            </div>

            <!-- 表达式预览 -->
            <el-form-item label="完整表达式" class="expression-preview">
              <el-input
                :model-value="getFullExpression()"
                disabled
                type="textarea"
                :rows="2"
              />
            </el-form-item>
          </template>
          </el-form>
        </SettingsSection>
      </section>

      <!-- ========== 状态配置（仅连线） ========== -->
      <section v-if="isSequenceFlow && activeTab === 'basic'" class="config-section">
        <SettingsSection
          title="实体状态"
          description="实际经过此连线时更新业务状态；未配置则保持原值，流程结束不会自动改为通过"
        >
          <template #summary>
            <el-tag size="small" :type="statusForm.entityStatusCode ? 'success' : 'info'">
              {{ selectedStatusName || '未配置' }}
            </el-tag>
          </template>
          <el-form :model="statusForm" label-width="100px" size="small">
          <el-form-item label="来源节点">
            <el-input v-model="statusForm.sourceNodeName" disabled />
          </el-form-item>
          
          <el-form-item label="目标节点">
            <el-input v-model="statusForm.targetNodeName" disabled />
          </el-form-item>
          
          <el-form-item label="实体状态">
            <template #label>
              <ConfigHelpLabel label="实体状态" content="从实体预定义的状态中选择" />
            </template>
            <el-select
              v-model="statusForm.entityStatusCode"
              placeholder="请选择实体状态"
              style="width: 100%"
              filterable
              clearable
            >
              <el-option-group label="📋 新建流程状态">
                <el-option 
                  v-for="status in entityStatusList.filter(s => s.statusCategory === 'NEW')" 
                  :key="status.id" 
                  :label="status.statusName" 
                  :value="status.statusCode"
                />
              </el-option-group>
              <el-option-group label="⏳ 审批中流程状态">
                <el-option 
                  v-for="status in entityStatusList.filter(s => s.statusCategory === 'PROCESSING')" 
                  :key="status.id" 
                  :label="status.statusName" 
                  :value="status.statusCode"
                />
              </el-option-group>
              <el-option-group label="✅ 已完成流程状态">
                <el-option 
                  v-for="status in entityStatusList.filter(s => s.statusCategory === 'COMPLETED')" 
                  :key="status.id" 
                  :label="status.statusName" 
                  :value="status.statusCode"
                />
              </el-option-group>
              <el-option-group label="❌ 终止流程状态">
                <el-option 
                  v-for="status in entityStatusList.filter(s => s.statusCategory === 'TERMINATED')" 
                  :key="status.id" 
                  :label="status.statusName" 
                  :value="status.statusCode"
                />
              </el-option-group>
            </el-select>
          </el-form-item>
          
          <el-form-item label="状态名称" v-if="selectedStatusName">
            <el-input v-model="selectedStatusName" disabled />
          </el-form-item>
          
          <el-form-item label="条件表达式" v-if="hasCondition">
            <template #label>
              <ConfigHelpLabel label="条件表达式" content="网关连线的判断条件" />
            </template>
            <el-input v-model="statusForm.conditionExpression" type="textarea" :rows="2" disabled />
          </el-form-item>
          
          <el-form-item label="说明">
            <el-input v-model="statusForm.description" type="textarea" :rows="2" placeholder="状态变更说明..." />
          </el-form-item>
          </el-form>
        </SettingsSection>
      </section>
      
      <!-- ========== 执行人配置（仅用户任务） ========== -->
      <section v-if="isUserTask && activeTab === 'basic'" class="config-section">
        <SettingsSection
          title="办理人配置"
          description="选择人员来源，并设置这些人员如何办理节点任务"
          default-expanded
          primary
        >
          <el-form :model="assigneeForm" label-width="100px" size="small">
          <el-form-item label="办理方式">
            <template #label>
              <ConfigHelpLabel label="办理方式" :content="handlingModeDescription" />
            </template>
            <el-radio-group v-model="assigneeForm.handlingMode">
              <el-radio-button value="CLAIM">抢占</el-radio-button>
              <el-radio-button value="COUNTERSIGN">会签</el-radio-button>
              <el-radio-button value="SEQUENTIAL">顺序</el-radio-button>
            </el-radio-group>
          </el-form-item>

          <el-form-item label="办理人来源">
            <el-select v-model="assigneeForm.assigneeType" @change="onAssigneeTypeChange" style="width: 100%">
              <el-option label="固定人员" value="user" />
              <template v-if="assigneeForm.handlingMode !== 'SEQUENTIAL'">
                <el-option label="用户组" value="group" />
                <el-option label="角色" value="role" />
                <el-option label="实体用户关系字段" value="entity_user_reference" />
                <el-option label="相对组织职务" value="relative_position" />
                <el-option label="使用其他节点审批人" value="node_reference" />
              </template>
              <el-option label="接口动态" value="interface" />
              <el-option
                v-if="assigneeForm.handlingMode === 'CLAIM'"
                label="全部启用用户"
                :value="ALL_ENABLED_USERS_ASSIGNEE_TYPE"
              />
            </el-select>
            <div v-if="assigneeForm.assigneeType === ALL_ENABLED_USERS_ASSIGNEE_TYPE" class="el-form-item__tip">
              所有启用用户共享一条待办，任一人可认领或直接办理。
            </div>
          </el-form-item>

          <el-form-item
            v-if="assigneeForm.assigneeType === 'user'"
            label="办理人员"
            :required="isMultiInstance && !canLeaveMultiInstanceAssignmentEmpty"
          >
            <EntitySelector
              v-model="assigneeForm.candidateUserIds"
              entity-type="USER"
              multiple
              enabled-only
              :ordered="assigneeForm.handlingMode === 'SEQUENTIAL'"
              value-key="code"
              placeholder="请选择办理人员"
              title="选择办理人员"
            />
          </el-form-item>

          <!-- 用户组选择 -->
          <template v-if="assigneeForm.assigneeType === 'group'">
            <el-form-item label="用户组">
              <template #label>
                <ConfigHelpLabel
                  label="用户组"
                  :content="isMultiInstance ? '组内启用用户分别收到自己的会签任务' : '组内任意成员可直接审批，也可先认领任务后稍后处理'"
                />
              </template>
              <div class="assignment-picker-row">
                <EntitySelector
                  v-model="assigneeForm.candidateGroupIds"
                  entity-type="GROUP"
                  value-key="code"
                  placeholder="请选择用户组"
                  multiple
                  enabled-only
                  @change="updateCandidateGroups"
                />
                <el-button
                  link
                  type="primary"
                  aria-label="配置用户组成员标签"
                  :disabled="!assigneeForm.candidateGroupIds.length"
                  @click="groupTagDialogVisible = true"
                >配置</el-button>
              </div>
            </el-form-item>
            <GroupTagConfigDialog
              v-model:visible="groupTagDialogVisible"
              v-model="assigneeForm.groupTags"
              :group-codes="assigneeForm.candidateGroupIds"
            />
          </template>

          <!-- 角色选择 -->
          <template v-if="assigneeForm.assigneeType === 'role'">
            <el-form-item label="角色">
              <template #label>
                <ConfigHelpLabel
                  label="角色"
                  :content="isMultiInstance ? '拥有该角色的启用用户分别收到自己的会签任务' : '拥有该角色的任意用户可直接审批，也可先认领任务后稍后处理'"
                />
              </template>
              <EntitySelector
                v-model="assigneeForm.candidateRoleIds"
                entity-type="ROLE"
                value-key="code"
                placeholder="请选择角色"
                multiple
                enabled-only
              />
            </el-form-item>
          </template>

          <!-- 引用同一流程中其他用户任务的审批人规则 -->
          <template v-if="assigneeForm.assigneeType === 'node_reference'">
            <el-form-item required>
              <template #label>
                <ConfigHelpLabel
                  label="引用节点"
                  content="直接引用所选节点的审批人规则，规则修改后同步生效且不复制人员名单；多人办理时按所选节点规则展开参与人。引用链最多 16 层且不能成环。"
                />
              </template>
              <el-select
                v-model="assigneeForm.referencedNodeId"
                filterable
                clearable
                placeholder="搜索并选择其他用户任务节点"
                no-data-text="当前流程没有可引用的其他用户任务"
                style="width: 100%"
                @change="onReferencedNodeChange"
              >
                <el-option
                  v-for="option in referencedUserTaskOptions"
                  :key="option.nodeId"
                  :label="option.nodeName ? `${option.nodeName} (${option.nodeId})` : option.label"
                  :value="option.nodeId"
                >
                  <span>{{ option.label }}</span>
                  <span v-if="option.nodeName" class="reference-node-id">{{ option.nodeId }}</span>
                </el-option>
              </el-select>
            </el-form-item>
          </template>

          <!-- 实体字段是设计器语义类型，保存时投影为受控人员解析器。 -->
          <template v-if="assigneeForm.assigneeType === 'entity_user_reference'">
            <el-form-item label="关系路径" required>
              <template #label>
                <ConfigHelpLabel label="关系路径" content="从流程绑定记录出发，展开实体关系，最后一级选择用户关系或存储用户 ID 的文本字段。文本字段只可作为终点。任意一级为多值时，最终可能返回多人。节点进入时读取最新记录值，最多支持 8 级。" />
              </template>
              <EntityUserRelationPathSelector
                v-model="assigneeForm.entityUserReference"
                :process-id="processId"
                :entity-code="boundEntity?.entityCode || ''"
                @state="state => entityUserPathState = state"
              />
            </el-form-item>

          </template>

          <!-- 相对组织职务是设计器语义类型，保存时投影为受控人员解析器。 -->
          <template v-if="assigneeForm.assigneeType === 'relative_position'">
            <el-form-item label="相对人员">
              <template #label>
                <ConfigHelpLabel label="相对人员" content="以所选人员的部门或组织为起点查找职务。发起人使用流程启动时的组织快照，其他来源在节点激活时取值。" />
              </template>
              <el-select
                v-model="assigneeForm.relativePosition.subject"
                style="width: 100%"
                @change="onRelativePositionSubjectChange"
              >
                <el-option v-for="(label, value) in RELATIVE_POSITION_SUBJECT_LABELS" :key="value" :label="label" :value="value" />
              </el-select>
            </el-form-item>

            <el-form-item v-if="assigneeForm.relativePosition.subject === 'ENTITY_USER_FIELD'" label="用户字段" required>
              <el-select
                v-model="assigneeForm.relativePosition.fieldCode"
                style="width: 100%"
                filterable
                placeholder="请选择已发布的单选用户字段"
                :no-data-text="boundEntity ? '绑定实体没有已发布的单选用户字段' : '请先为流程绑定实体'"
                @change="assigneeForm.relativePosition.entityCode = boundEntity?.entityCode || ''"
              >
                <el-option
                  v-for="field in relativePositionUserFields"
                  :key="field.fieldCode"
                  :label="field.fieldName || field.fieldCode"
                  :value="field.fieldCode"
                />
              </el-select>
            </el-form-item>

            <el-form-item v-if="assigneeForm.relativePosition.subject === 'PREDECESSOR_HANDLER'" label="前序节点" required>
              <el-select
                v-model="assigneeForm.relativePosition.sourceNodeId"
                style="width: 100%"
                filterable
                placeholder="请选择必经的单人审批节点"
                no-data-text="没有符合条件的前序审批节点"
              >
                <el-option
                  v-for="option in relativePositionPredecessorOptions"
                  :key="option.nodeId"
                  :label="option.label"
                  :value="option.nodeId"
                />
              </el-select>
            </el-form-item>

            <el-form-item label="职务" required>
              <template #label>
                <ConfigHelpLabel label="职务" content="按相对人员的部门或组织定位职务任职人。任职变化只影响尚未创建的后续任务。" />
              </template>
              <div class="assignment-picker-row">
                <EntitySelector
                  v-model="assigneeForm.relativePosition.positionCode"
                  entity-type="POSITION"
                  value-key="code"
                  placeholder="请选择启用职务"
                  :data-source="relativePositionDataSource"
                  enabled-only
                />
                <el-button link type="primary" aria-label="配置相对职务" @click="openRelativePositionDialog">配置</el-button>
              </div>
            </el-form-item>

            <el-dialog
              v-model="relativePositionDialogVisible"
              title="配置相对职务"
              width="min(720px, 94vw)"
              top="8vh"
              append-to-body
              destroy-on-close
              :close-on-click-modal="false"
              class="node-assignment-dialog"
              @close="clearRelativePositionPreview"
            >
              <el-form :model="relativePositionDraft" label-width="100px" size="small">
                <el-form-item label="组织锚点" required>
                  <el-radio-group
                    v-model="relativePositionDraft.anchor"
                    @change="onRelativePositionAnchorChanged"
                  >
                    <el-radio-button value="DEPARTMENT">所属部门</el-radio-button>
                    <el-radio-button value="ORGANIZATION">所属组织</el-radio-button>
                  </el-radio-group>
                </el-form-item>

                <el-form-item label="查找方式" required>
                  <el-select
                    v-model="relativePositionDraft.hierarchy.mode"
                    style="width: 100%"
                    @change="onRelativeHierarchyModeChanged"
                  >
                    <el-option label="当前单位" value="SELF" />
                    <el-option label="固定父级" value="FIXED_ANCESTOR" />
                    <el-option label="就近向上查找有任职人的单位" value="NEAREST_WITH_HOLDER" />
                    <el-option label="指定业务层级" value="BUSINESS_LEVEL" />
                  </el-select>
                </el-form-item>

                <el-form-item
                  v-if="relativePositionDraft.hierarchy.mode === 'FIXED_ANCESTOR'"
                  label="上溯层数"
                  required
                >
                  <template #label>
                    <ConfigHelpLabel label="上溯层数" content="1 表示直接父节点，按原始组织树父子边计数" />
                  </template>
                  <el-input-number
                    v-model="relativePositionDraft.hierarchy.ancestorHops"
                    :min="1"
                    :max="32"
                    controls-position="right"
                    style="width: 100%"
                    @change="clearRelativePositionPreview"
                  />
                </el-form-item>

                <template v-if="relativePositionDraft.hierarchy.mode === 'NEAREST_WITH_HOLDER'">
                  <el-form-item label="起始层级" required>
                    <el-radio-group
                      v-model="relativePositionDraft.hierarchy.startLevel"
                      @change="clearRelativePositionPreview"
                    >
                      <el-radio-button :value="0">包含本级</el-radio-button>
                      <el-radio-button :value="1">从直接父级</el-radio-button>
                    </el-radio-group>
                  </el-form-item>
                  <el-form-item label="最大上溯" required>
                    <template #label>
                      <ConfigHelpLabel label="最大上溯" content="命中第一个存在有效任职人的单位后立即停止" />
                    </template>
                    <el-input-number
                      v-model="relativePositionDraft.hierarchy.maxHops"
                      :min="1"
                      :max="32"
                      controls-position="right"
                      style="width: 100%"
                      @change="clearRelativePositionPreview"
                    />
                  </el-form-item>
                  <el-form-item label="单位类型" required>
                    <el-checkbox-group
                      v-model="relativePositionDraft.hierarchy.eligibleUnitTypes"
                      @change="clearRelativePositionPreview"
                    >
                      <el-checkbox value="dept">部门</el-checkbox>
                      <el-checkbox value="org">组织</el-checkbox>
                    </el-checkbox-group>
                  </el-form-item>
                </template>

                <el-form-item
                  v-if="relativePositionDraft.hierarchy.mode === 'BUSINESS_LEVEL'"
                  label="业务层级"
                  required
                >
                  <el-select
                    v-model="relativePositionDraft.hierarchy.businessLevelCode"
                    filterable
                    clearable
                    placeholder="请选择目标业务层级"
                    style="width: 100%"
                    @change="clearRelativePositionPreview"
                  >
                    <el-option
                      v-for="level in organizationBusinessLevels"
                      :key="level.code"
                      :label="level.name"
                      :value="level.code"
                    />
                  </el-select>
                </el-form-item>

                <el-alert
                  :title="relativePositionSummaryText"
                  type="success"
                  :closable="false"
                  show-icon
                  class="relative-position-summary"
                />

                <SettingsSection
                  title="配置试算"
                  description="用样例用户代入相对人员，试算组织路径和任职人"
                >
                  <el-form-item label="样例用户">
                    <UserSelector
                      v-model="relativePositionSampleUserId"
                      value-key="id"
                      placeholder="请选择样例用户"
                      title="选择样例用户"
                      @change="clearRelativePositionPreview"
                    />
                  </el-form-item>
                  <el-form-item>
                    <el-button
                      type="primary"
                      plain
                      :loading="relativePositionPreviewLoading"
                      @click="runRelativePositionPreview"
                    >
                      试算审批人
                    </el-button>
                  </el-form-item>

                  <div v-if="relativePositionPreviewResult" class="relative-position-preview">
                    <el-alert
                      :title="relativePositionPreviewTitle"
                      :description="relativePositionPreviewResult.reasonMessage || relativePositionPreviewResult.warnings?.join('；') || ''"
                      :type="relativePositionPreviewResult.holders?.length ? 'success' : 'warning'"
                      :closable="false"
                      show-icon
                    />
                    <el-descriptions :column="1" border size="small">
                      <el-descriptions-item label="锚点单位">
                        {{ previewUnitLabel(relativePositionPreviewResult.anchorUnit) }}
                      </el-descriptions-item>
                      <el-descriptions-item label="命中单位">
                        {{ previewUnitLabel(relativePositionPreviewResult.matchedUnit) }}
                      </el-descriptions-item>
                      <el-descriptions-item label="任职人">
                        <template v-if="relativePositionPreviewResult.holders?.length">
                          <el-tag
                            v-for="holder in relativePositionPreviewResult.holders"
                            :key="holder.userId"
                            size="small"
                            class="relative-position-holder"
                          >
                            {{ holder.displayName || holder.username || holder.userId }}
                          </el-tag>
                        </template>
                        <span v-else>-</span>
                      </el-descriptions-item>
                    </el-descriptions>
                    <el-table
                      v-if="relativePositionPreviewResult.scannedUnits?.length"
                      :data="relativePositionPreviewResult.scannedUnits"
                      border
                      size="small"
                      class="relative-position-trace"
                    >
                      <el-table-column prop="depth" label="层数" width="58" />
                      <el-table-column label="扫描单位" min-width="150">
                        <template #default="{ row }">{{ previewUnitLabel(row) }}</template>
                      </el-table-column>
                      <el-table-column prop="result" label="结果" min-width="110" />
                    </el-table>
                  </div>
                  <el-alert
                    v-else-if="relativePositionPreviewError"
                    :title="relativePositionPreviewError"
                    type="error"
                    :closable="false"
                    show-icon
                  >
                    <template #default>
                      <el-button link type="primary" @click="runRelativePositionPreview">重试试算</el-button>
                    </template>
                  </el-alert>
                </SettingsSection>
              </el-form>
              <template #footer>
                <el-button @click="relativePositionDialogVisible = false">取消</el-button>
                <el-button type="primary" @click="confirmRelativePositionConfig">确定</el-button>
              </template>
            </el-dialog>
          </template>

          <!-- 接口动态 -->
          <template v-if="assigneeForm.assigneeType === 'interface'">
            <el-form-item label="人员接口" required>
              <template #label>
                <ConfigHelpLabel
                  label="人员接口"
                  help-key="process.personResolver"
                  :content="`${getConfigFieldHelp('process.personResolver')}平台固定传入流程、节点、实体和操作人上下文。`"
                />
              </template>
              <ExtensionCapabilityPicker
                v-model="assigneeForm.resolverCode"
                capability-type="PERSON_RESOLVER"
                placeholder="输入名称或编码搜索人员接口"
                :context-params="assigneeResolverContext"
                :current-option="assigneeResolverCurrentOption"
                @selected="onAssigneeResolverSelected"
              />
            </el-form-item>

            <el-form-item>
              <template #label>
                <JsonConfigLabel
                  label="extraParams"
                  help-key="process.assigneeExtraParams"
                />
              </template>
              <el-input
                v-model="assigneeForm.extraParamsText"
                type="textarea"
                :rows="4"
                placeholder='JSON 对象，例如 {"level": 2}'
              />
            </el-form-item>
          </template>
          
          <SettingsSection
            v-if="assigneeForm.handlingMode === 'COUNTERSIGN'"
            title="会签规则"
            description="设置通过率和结束时机"
          >
            <el-form-item label="通过率阈值">
              <el-input-number
                v-model="assigneeForm.multiInstanceCompletionRate"
                :min="1"
                :max="100"
                :step="1"
                controls-position="right"
              />
              <span class="assignment-rate-unit">%</span>
            </el-form-item>

            <el-form-item>
              <template #label>
                <ConfigHelpLabel
                  label="等待全部办理"
                  help-key="process.multiInstanceCompletionCondition"
                />
              </template>
              <el-switch v-model="assigneeForm.multiInstanceNeedAllApprovers" />
            </el-form-item>
          </SettingsSection>
          </el-form>
        </SettingsSection>
      </section>

      <!-- ========== 服务配置（服务任务） ========== -->
      <section v-if="isServiceTask && activeTab === 'basic'" class="config-section">
        <SettingsSection
          title="服务调用"
          description="执行 Java、Spring Bean、表达式或 REST 请求"
          default-expanded
          primary
        >
          <el-form :model="serviceForm" label-width="100px" size="small">
          <el-form-item label="实现类型">
            <template #label>
              <ConfigHelpLabel
                label="实现类型"
                help-key="process.serviceImplementationType"
              />
            </template>
            <el-radio-group v-model="serviceForm.implementationType" @change="onServiceTypeChange">
              <el-radio-button value="class">Java类</el-radio-button>
              <el-radio-button value="expression">表达式</el-radio-button>
              <el-radio-button value="delegateExpression">Spring Bean</el-radio-button>
              <el-radio-button value="rest">REST接口</el-radio-button>
            </el-radio-group>
          </el-form-item>
          
          <!-- Java类/表达式/Spring Bean 配置 -->
          <template v-if="serviceForm.implementationType !== 'rest'">
            <el-form-item label="实现">
              <el-input 
                v-model="serviceForm.implementation" 
                :placeholder="servicePlaceholder"
              />
            </el-form-item>
          </template>
          
          <!-- REST接口配置 -->
          <template v-else>
            <el-form-item label="请求方式">
              <el-radio-group v-model="restForm.method">
                <el-radio-button value="GET">GET</el-radio-button>
                <el-radio-button value="POST">POST</el-radio-button>
                <el-radio-button value="PUT">PUT</el-radio-button>
                <el-radio-button value="DELETE">DELETE</el-radio-button>
              </el-radio-group>
            </el-form-item>
            
            <el-form-item label="请求URL">
              <template #label>
                <ConfigHelpLabel label="请求URL" content="支持流程变量表达式，如：${userId}" />
              </template>
              <el-input 
                v-model="restForm.url" 
                placeholder="如：https://api.example.com/users/${userId}"
              />
            </el-form-item>
            
            <el-form-item label="Content-Type">
              <template #label>
                <ConfigHelpLabel label="Content-Type" content="当前运行时仅支持 application/json" />
              </template>
              <el-select v-model="restForm.contentType">
                <el-option label="application/json" value="application/json" />
              </el-select>
            </el-form-item>
            
            <el-form-item>
              <template #label>
                <JsonConfigLabel
                  label="请求头(Headers)"
                  help-key="process.restHeaders"
                />
              </template>
              <el-input 
                v-model="restForm.headers" 
                type="textarea"
                :rows="3"
                placeholder='{"X-Business-Ref":"${businessRef}","X-Client-Type":"workflow"}'
              />
            </el-form-item>
            
            <el-form-item v-if="restForm.method !== 'GET'">
              <template #label>
                <JsonConfigLabel
                  label="请求体(Body)"
                  help-key="process.restBody"
                />
              </template>
              <el-input 
                v-model="restForm.body" 
                type="textarea"
                :rows="5"
                :placeholder="getRestBodyPlaceholder()"
                class="code-input"
              />
            </el-form-item>
            
            <el-form-item>
              <template #label>
                <JsonConfigLabel
                  label="查询参数"
                  help-key="process.restQueryParams"
                />
              </template>
              <el-input 
                v-model="restForm.queryParams" 
                type="textarea"
                :rows="2"
                placeholder='{"page": "${page}", "size": "10"}'
              />
            </el-form-item>
            
            <SettingsSection
              title="可靠性与结果"
              description="超时、重试、错误策略和响应变量映射"
            >
              <template #summary>
                <el-tag size="small" type="info">
                  {{ restForm.timeout }} 秒 / {{ restForm.retryCount }} 次重试
                </el-tag>
              </template>

              <el-row :gutter="10">
                <el-col :span="12">
                  <el-form-item label="总超时(秒)">
                    <template #label>
                      <ConfigHelpLabel label="总超时(秒)" content="全部重试与等待共用此时间，实际执行受系统超时上限限制。" />
                    </template>
                    <el-input-number v-model="restForm.timeout" :min="1" :max="120" style="width: 100%" />
                  </el-form-item>
                </el-col>
                <el-col :span="12">
                  <el-form-item label="重试次数">
                    <el-input-number v-model="restForm.retryCount" :min="0" :max="5" style="width: 100%" />
                  </el-form-item>
                </el-col>
              </el-row>

              <el-form-item label="错误处理">
                <el-radio-group v-model="restForm.errorHandling">
                  <el-radio value="throw">抛出异常终止流程</el-radio>
                  <el-radio value="continue">记录错误继续流程</el-radio>
                  <el-radio value="ignore">忽略错误</el-radio>
                </el-radio-group>
              </el-form-item>

              <el-form-item>
                <template #label>
                  <JsonConfigLabel
                    label="结果映射"
                    help-key="process.restResultMapping"
                  />
                </template>
                <el-input
                  v-model="restForm.resultMapping"
                  type="textarea"
                  :rows="3"
                  placeholder='{"data.id": "userId", "data.status": "status", "code": "resultCode"}'
                />
              </el-form-item>
            </SettingsSection>
          </template>
          
          <el-form-item label="结果变量" v-if="serviceForm.implementationType !== 'rest'">
            <el-input 
              v-model="serviceForm.resultVariable" 
              placeholder="存储结果到变量"
            />
          </el-form-item>
          </el-form>
        </SettingsSection>
      </section>
      
      <!-- ========== 发送配置（发送任务） ========== -->
      <section v-if="isSendTask && activeTab === 'basic'" class="config-section">
        <SettingsSection
          title="发送消息"
          description="配置消息渠道、接收人和内容模板"
          default-expanded
          primary
        >
          <el-form :model="sendForm" label-width="100px" size="small">
          <el-form-item label="发送渠道">
            <template #label>
              <ConfigHelpLabel label="发送渠道" content="当前运行时仅支持站内信" />
            </template>
            <el-checkbox-group v-model="sendForm.channels">
              <el-checkbox label="message">站内信</el-checkbox>
            </el-checkbox-group>
          </el-form-item>
          
          <el-form-item label="接收人">
            <el-input 
              v-model="sendForm.to" 
              placeholder="用户名、用户ID或变量，如：${approverUsername}"
            />
          </el-form-item>
          
          <el-form-item label="消息标题">
            <el-input 
              v-model="sendForm.subject" 
              placeholder="消息标题模板"
            />
          </el-form-item>
          
          <el-form-item label="消息内容">
            <el-input 
              v-model="sendForm.content" 
              type="textarea"
              :rows="4"
              placeholder="支持变量如：${processName} 已提交，请审批"
            />
          </el-form-item>
          
          <el-form-item label="消息模板">
            <el-select v-model="sendForm.templateKey" placeholder="选择消息模板" clearable>
              <el-option label="流程提交通知" value="PROCESS_SUBMIT" />
              <el-option label="审批通过通知" value="APPROVE_PASS" />
              <el-option label="审批拒绝通知" value="APPROVE_REJECT" />
            </el-select>
          </el-form-item>
          </el-form>
        </SettingsSection>
      </section>
      
      <!-- ========== 接收配置（接收任务） ========== -->
      <section v-if="isReceiveTask && activeTab === 'basic'" class="config-section">
        <SettingsSection
          title="接收消息"
          description="等待外部系统或事件触发后继续流程"
          default-expanded
          primary
        >
          <el-form :model="receiveForm" label-width="100px" size="small">
          <el-form-item label="消息名称">
            <template #label>
              <ConfigHelpLabel label="消息名称" content="外部系统需要发送此名称的消息来触发流程继续" />
            </template>
            <el-input 
              v-model="receiveForm.messageRef" 
              placeholder="如：paymentCallback"
            />
          </el-form-item>
          
          <el-form-item label="超时设置">
            <el-switch v-model="receiveForm.hasTimeout" />
          </el-form-item>
          
          <template v-if="receiveForm.hasTimeout">
            <el-form-item label="超时时间">
              <el-input-number v-model="receiveForm.timeout" :min="1" style="width: 120px" />
              <el-select v-model="receiveForm.timeoutUnit" style="width: 100px; margin-left: 8px">
                <el-option label="分钟" value="MINUTE" />
                <el-option label="小时" value="HOUR" />
                <el-option label="天" value="DAY" />
              </el-select>
            </el-form-item>
            
            <el-form-item label="超时处理">
              <el-radio-group v-model="receiveForm.timeoutAction">
                <el-radio value="error">抛出异常</el-radio>
                <el-radio value="continue">继续执行</el-radio>
              </el-radio-group>
            </el-form-item>
          </template>
          </el-form>
        </SettingsSection>
      </section>
      
      <!-- ========== 手动任务配置（手动任务） ========== -->
      <section v-if="isManualTask && activeTab === 'basic'" class="config-section">
        <SettingsSection
          title="线下任务"
          description="记录需要在流程系统外完成的工作"
          default-expanded
          primary
        >
          <el-form :model="manualForm" label-width="100px" size="small">
          <el-form-item label="任务描述">
            <el-input 
              v-model="manualForm.description" 
              type="textarea"
              :rows="3"
              placeholder="描述需要完成的线下工作..."
            />
          </el-form-item>
          
          <el-form-item label="完成条件">
            <el-input 
              v-model="manualForm.completionCriteria" 
              type="textarea"
              :rows="2"
              placeholder="说明任务完成的判断标准..."
            />
          </el-form-item>
          
          <el-form-item label="负责人">
            <template #label>
              <ConfigHelpLabel label="负责人" content="仅作记录，不发送待办" />
            </template>
            <el-input 
              v-model="manualForm.responsible" 
              placeholder="负责完成此任务的人员"
            />
          </el-form-item>
          
          <el-form-item label="预计工时">
            <el-input-number v-model="manualForm.estimatedHours" :min="0" :precision="1" />
            <span class="unit">小时</span>
          </el-form-item>
          </el-form>
        </SettingsSection>
      </section>
      
      <!-- ========== 业务规则配置（业务规则任务） ========== -->
      <section v-if="isBusinessRuleTask && activeTab === 'basic'" class="config-section">
        <SettingsSection
          title="业务规则"
          description="执行 DMN 决策并映射输入输出变量"
          default-expanded
          primary
        >
          <el-form :model="ruleForm" label-width="100px" size="small">
          <el-form-item label="决策表Key">
            <template #label>
              <ConfigHelpLabel label="决策表Key" content="关联的DMN决策表定义Key" />
            </template>
            <el-input 
              v-model="ruleForm.decisionRef" 
              placeholder="如：approvalLevelDecision"
            />
          </el-form-item>
          
          <el-form-item>
            <template #label>
              <JsonConfigLabel
                label="输入变量"
                help-key="process.dmnInputVariables"
              />
            </template>
            <el-input 
              v-model="ruleForm.inputVariables" 
              type="textarea"
              :rows="3"
              placeholder='{"amount": "${amount}", "dept": "${department}"}'
            />
          </el-form-item>
          
          <el-form-item label="结果变量">
            <template #label>
              <ConfigHelpLabel label="结果变量" content="存储决策结果的变量名" />
            </template>
            <el-input 
              v-model="ruleForm.resultVariable" 
              placeholder="如：decisionResult"
            />
          </el-form-item>
          
          <el-form-item label="映射结果">
            <template #label>
              <ConfigHelpLabel label="映射结果" content="是否将决策结果映射到流程变量" />
            </template>
            <el-switch v-model="ruleForm.mapDecisionResult" />
          </el-form-item>
          </el-form>
        </SettingsSection>
      </section>
      
      <section v-if="isSubProcess && activeTab === 'basic'" class="config-section">
        <SettingsSection title="子流程来源" default-expanded primary>
          <el-radio-group v-model="subProcessSource">
            <el-radio value="embedded">当前内嵌子流程</el-radio>
            <el-radio value="existing">调用已有流程</el-radio>
          </el-radio-group>
          <el-alert v-if="subProcessSource === 'existing'" class="mt-12" type="info" :closable="false"
            title="应用后使用所选流程替换内部节点，保留外部连线；可通过撤销恢复。" />
        </SettingsSection>
      </section>
      <!-- 内嵌子流程切换为调用活动后，父流程由引擎等待被调用流程结束再继续。 -->
      <section v-if="(isCallActivity || (isSubProcess && subProcessSource === 'existing')) && activeTab === 'basic'" class="config-section">
        <SettingsSection
          title="调用流程"
          description="调用另一个独立流程并配置参数映射"
          :default-expanded="isCallActivity"
          primary
        >
          <el-form :model="callForm" label-width="100px" size="small">
          <el-form-item label="已有流程">
            <template #label>
              <ConfigHelpLabel label="已有流程" content="选择其他已发布流程，子流程结束后父流程继续执行。可调用绑定其他实体的流程。" />
            </template>
            <CalledProcessPicker
              v-model="callForm.calledElement"
              :exclude-process-id="processId"
              :allow-manual-key="callForm.entityBinding !== 'existing' && !legacyCaseCall"
              @update:model-value="callForm.callActivityType = 'bpmn'"
            />
          </el-form-item>

          <el-alert v-if="legacyCaseCall" type="warning" :closable="false"
            title="此节点保存了旧案例调用，请重新选择已发布的 BPMN 流程。" />

          <SettingsSection
            title="参数传递"
            description="父流程与子流程之间的变量和业务键映射"
          >
            <template #summary>
              <el-tag size="small" type="info">
                {{ callForm.inputParameters || callForm.outputParameters ? '已配置映射' : '未配置映射' }}
              </el-tag>
            </template>

            <el-form-item>
              <template #label>
                <JsonConfigLabel
                  label="输入参数"
                  help-key="process.callInputParameters"
                />
              </template>
              <el-input
                v-model="callForm.inputParameters"
                type="textarea"
                :rows="3"
                :aria-describedby="`${callParameterHelpId}-input`"
                placeholder='{"subProcessVar": "${parentVar}"}'
              />
              <div :id="`${callParameterHelpId}-input`" class="call-parameter-help">
                启动子流程时，从父流程读取值并写入子流程的流程变量。
              </div>
            </el-form-item>

            <el-form-item>
              <template #label>
                <JsonConfigLabel
                  label="输出参数"
                  help-key="process.callOutputParameters"
                />
              </template>
              <el-input
                v-model="callForm.outputParameters"
                type="textarea"
                :rows="3"
                :aria-describedby="`${callParameterHelpId}-output`"
                placeholder='{"parentResult": "${subProcessResult}"}'
              />
              <div :id="`${callParameterHelpId}-output`" class="call-parameter-help">
                子流程结束时，从子流程读取值并写入父流程的流程变量。
              </div>
            </el-form-item>

            <el-form-item label="业务Key">
              <el-input
                v-model="callForm.businessKey"
                placeholder="子流程的业务Key"
              />
            </el-form-item>
          </SettingsSection>
          </el-form>
        </SettingsSection>
      </section>

      <!-- ========== 基本配置（所有节点都有） ========== -->
      <section v-show="activeTab === 'basic'" class="config-section">
        <SettingsSection
          title="基本配置"
          description="查看节点标识，编辑画布名称和设计备注"
          :default-expanded="!hasTypeSpecificCommonSection"
        >
          <el-form :model="basicForm" label-width="100px" size="small">
            <el-form-item label="节点ID">
              <el-input v-model="basicForm.id" disabled />
            </el-form-item>

            <el-form-item label="节点名称">
              <el-input v-model="basicForm.name" :placeholder="getNamePlaceholder()" />
            </el-form-item>

            <el-form-item v-if="supportsNodeCode" label="节点编码">
              <template #label>
                <ConfigHelpLabel label="节点编码" content="供表单规则识别当前节点。同一流程内唯一，留空时表单读取空值。" />
              </template>
              <el-input v-model.trim="basicForm.code" placeholder="例如：finance_review" maxlength="64" clearable />
            </el-form-item>

            <template v-if="isUserTask">
              <el-alert
                v-if="unresolvedNodeFormBinding"
                class="legacy-form-binding-alert"
                type="warning"
                :closable="false"
                show-icon
              >
                <template #title>检测到无法识别的历史节点表单绑定</template>
                {{ unresolvedNodeFormBindingMessage }}。当前值将原样保留；只有主动选择“使用实体默认表单”或具体表单后才会清理。
              </el-alert>

              <el-form-item label="节点表单" class="node-form-item">
                <template #label>
                  <ConfigHelpLabel label="节点表单" content="默认模式应用时绑定当前默认表单，发布时锁定其版本快照。自定义组件表单仍通过实体表单定义统一绑定。" />
                </template>
                <div class="node-form-controls">
                  <el-select
                    v-model="formConfig.entityFormId"
                    placeholder="请选择节点表单"
                    aria-label="节点表单"
                    class="node-form-select"
                    filterable
                    :loading="nodeFormInitializing || entityFormsLoading"
                    :disabled="!boundEntity"
                    @change="onEntityFormChange"
                  >
                    <el-option :label="defaultEntityFormOptionLabel" :value="DEFAULT_NODE_FORM_VALUE">
                      <div class="form-option">
                        <span class="form-name">{{ defaultEntityFormOptionLabel }}</span>
                        <el-tag v-if="defaultEntityForm?.customComponent" size="small" type="warning">
                          自定义组件
                        </el-tag>
                      </div>
                    </el-option>
                    <el-option
                      v-if="unresolvedNodeFormBinding"
                      :label="unresolvedNodeFormBindingOptionLabel"
                      :value="unresolvedNodeFormBinding.selectionValue"
                      disabled
                    />
                    <el-option
                      v-for="form in entityFormOptions"
                      :key="form.id"
                      :label="formatNodeFormOptionLabel(form)"
                      :value="String(form.id)"
                    >
                      <div class="form-option">
                        <span class="form-name">{{ formatNodeFormOptionLabel(form) }}</span>
                        <el-tag v-if="form.customComponent" size="small" type="warning">自定义组件</el-tag>
                        <el-tag v-if="Array.isArray(form.fields)" size="small" type="info">
                          {{ form.fields.length }}个字段
                        </el-tag>
                      </div>
                    </el-option>
                  </el-select>
                  <el-tooltip
                    v-if="hasResolvedEntityFormSelection"
                    content="开启后，本节点所有办理表单均不可编辑，并覆盖表单字段的“审批可编辑”配置。"
                    :trigger="['hover', 'focus']"
                    placement="top"
                  >
                    <el-switch
                      v-model="formConfig.isReadonly"
                      aria-label="强制只读"
                      inline-prompt
                      active-text="强制只读"
                      inactive-text="强制只读"
                      :width="72"
                    />
                  </el-tooltip>
                </div>
                <div
                  v-if="boundEntity && !entityFormsLoading && entityFormOptions.length === 0"
                  class="form-status"
                >
                  暂无可用表单，请先
                  <el-button type="primary" link size="small" @click="goToFormDesign">创建表单</el-button>
                </div>
                <div class="form-status" v-if="!boundEntity">
                  当前流程未绑定实体，无法指定实体表单
                </div>
                <div v-if="selectedEntityForm?.customComponent" class="custom-component-form-status">
                  <el-tag size="small" type="warning">自定义组件表单</el-tag>
                  <span>
                    渲染组件：{{ selectedEntityForm.customComponent }}
                  </span>
                </div>
              </el-form-item>
            </template>

            <el-form-item v-if="isUserTask" label="待办优先级">
              <template #label>
                <ConfigHelpLabel
                  label="待办优先级"
                  content="仅影响流程发布后新产生的待办：首页标签、优先级筛选和默认排序。选择继承时跟随流程基本信息中的默认待办优先级；流程和节点都未配置时按普通处理。不影响 SLA 计时与超时状态。"
                />
              </template>
              <el-select
                v-model="taskPriorityForm.value"
                style="width: 100%"
                aria-label="待办优先级"
              >
                <el-option
                  :label="`继承流程默认（${processDefaultPriorityLabel}）`"
                  :value="TASK_PRIORITY_INHERIT"
                />
                <el-option
                  v-for="option in TASK_PRIORITY_OPTIONS"
                  :key="option.value"
                  :label="option.label"
                  :value="option.value"
                />
              </el-select>
            </el-form-item>

            <el-form-item label="设计备注" class="doc-item">
              <el-input
                v-model="basicForm.documentation"
                type="textarea"
                :rows="3"
                placeholder="记录节点设计说明..."
              />
            </el-form-item>
          </el-form>
        </SettingsSection>
      </section>

      <!-- Historical script nodes are read-only and cannot be published. -->
      <section v-if="isScriptTask && activeTab === 'basic'" class="config-section">
        <el-alert
          type="error"
          :closable="false"
          title="脚本任务已禁用"
          description="生产运行时不会执行脚本。请将该节点替换为已注册的服务任务或流程动作后再发布。"
          show-icon
        />
      </section>

      <!-- ========== 操作权限（用户任务） ========== -->
      <section v-if="isUserTask && activeTab === 'basic'" class="config-section">
        <SettingsSection
          title="操作权限"
          description="控制当前节点是否允许转办、加签、终止和发起人撤回"
        >
          <NodeOperationPermissions v-model="assigneeForm" />
        </SettingsSection>
      </section>
      
      <!-- ========== 审批配置（仅用户任务） ========== -->
      <section v-if="isUserTask && activeTab === 'basic'" class="config-section">
        <SettingsSection
          title="审批设置"
          description="配置审批意见和用户可选择的审批操作"
          primary
        >
          <el-form :model="approvalForm" size="small">
          <div class="approval-settings-row">
            <el-form-item label="启用审批">
              <el-switch v-model="approvalForm.enabled" aria-label="启用审批" />
            </el-form-item>
            <el-form-item v-if="approvalForm.enabled" label="审批意见名称">
              <el-input v-model="approvalForm.commentLabel" placeholder="如：审批意见、审批备注" />
            </el-form-item>
          </div>

          <template v-if="approvalForm.enabled">
            <el-divider>审批选项</el-divider>

            <p class="approval-fields-help">办理时，所选实体字段须在当前表单中可填写才会校验。选中审批意见会显示意见输入框。</p>
            <div class="approval-options-list">
              <div v-for="(option, index) in approvalForm.options" :key="index" class="approval-option-item">
                <el-input v-model="option.label" placeholder="选项名称" size="small" />
                <el-input v-model="option.value" placeholder="选项值" size="small" />
                <el-select
                  :model-value="approvalRequiredSelection(option)"
                  multiple filterable collapse-tags collapse-tags-tooltip
                  aria-label="追加必填字段"
                  placeholder="必填字段"
                  @update:model-value="setApprovalRequiredSelection(option, $event)"
                >
                  <el-option :label="approvalForm.commentLabel || '审批意见'" :value="APPROVAL_COMMENT_CHOICE" />
                  <el-option
                    v-for="field in approvalFieldOptions"
                    :key="field.fieldCode"
                    :label="field.label"
                    :value="APPROVAL_FIELD_CHOICE_PREFIX + field.fieldCode"
                  />
                </el-select>
                <div class="approval-option-actions">
                  <el-tooltip content="显示审批意见" placement="top">
                    <el-button
                      :type="option.showComment !== false ? 'primary' : ''"
                      :aria-pressed="option.showComment !== false"
                      link
                      size="small" aria-label="切换审批意见显示" title="切换审批意见显示"
                      @click="toggleApprovalComment(option)"
                    >
                      <el-icon><View /></el-icon>
                    </el-button>
                  </el-tooltip>
                  <el-tooltip content="删除" placement="top">
                    <el-button
                      type="danger"
                      link
                      size="small" aria-label="删除审批选项" title="删除审批选项"
                      @click="removeApprovalOption(index)"
                      :disabled="approvalForm.options.length <= 1"
                    >
                      <el-icon><Delete /></el-icon>
                    </el-button>
                  </el-tooltip>
                </div>
              </div>
              <el-button type="primary" link size="small" @click="addApprovalOption">
                <el-icon><Plus /></el-icon> 添加选项
              </el-button>
            </div>
          </template>
          </el-form>
        </SettingsSection>
      </section>
      
      <!-- ========== 审批人预览与改选（仅用户任务） ========== -->
      <section
        v-if="isUserTask && activeTab === 'basic' && assigneeForm.assigneeType !== ALL_ENABLED_USERS_ASSIGNEE_TYPE"
        class="config-section"
      >
        <el-form :model="assigneeForm" label-width="100px" size="small">
          <NextApproverConfigEditor
            ref="nextApproverConfigEditorRef"
            v-model="assigneeForm.nextApproverSelection"
            :process-id="processId"
            :entity-code="boundEntity?.entityCode || ''"
            :allow-editing="assigneeForm.handlingMode !== 'SEQUENTIAL'"
            :organization-business-levels="organizationBusinessLevels"
          />
        </el-form>
      </section>

      <!-- ========== 知会配置 ========== -->
      <section v-if="isCcConfigurable && activeTab === 'advanced'" class="config-section">
        <SettingsSection
          title="知会配置"
          description="按任务时机向指定人员发送协同通知"
          :default-expanded="false"
          primary
        >
          <el-form :model="ccForm" label-width="120px" size="small">
          <el-form-item label="启用知会">
            <el-switch v-model="ccForm.enabled" />
          </el-form-item>
          <template v-if="ccForm.enabled">
            <el-form-item label="触发时机">
              <template #label>
                <ConfigHelpLabel
                  label="触发时机"
                  :content="isUserTask ? '流程实际到达此节点并创建任务、或完成此节点任务时触发知会。' : '流程执行到此知会节点时触发知会。'"
                />
              </template>
              <el-select v-model="ccForm.timings" multiple style="width:100%">
                <el-option v-if="isUserTask" label="任务创建时" value="TASK_CREATE" />
                <el-option v-if="isUserTask" label="任务完成时" value="TASK_COMPLETE" />
                <el-option v-if="isServiceTask || isSendTask" label="执行到知会节点" value="EXPLICIT" />
              </el-select>
            </el-form-item>
            <el-form-item label="通知渠道">
              <template #label>
                <ConfigHelpLabel label="通知渠道" content="邮件、短信通过后端注册通知渠道扩展，不在流程事务内直接发送" />
              </template>
              <el-checkbox-group v-model="ccForm.channels">
                <el-checkbox label="IN_APP">站内知会</el-checkbox>
              </el-checkbox-group>
            </el-form-item>
            <el-form-item label="包含当前办理人">
              <template #label>
                <ConfigHelpLabel label="包含当前办理人" content="关闭时，收件人规则中的当前办理人也会被排除；需要本人接收知会时请开启。" />
              </template>
              <el-switch v-model="ccForm.includeOperator" />
            </el-form-item>
            <el-form-item v-if="isUserTask" label="允许手工知会">
              <template #label>
                <ConfigHelpLabel
                  label="允许手工知会"
                  help-key="process.allowManualCc"
                />
              </template>
              <el-switch v-model="ccForm.allowManualCc" />
            </el-form-item>
            <SettingsSection
              title="收件人与展示"
              description="配置收件人规则及知会列表中的说明"
              :default-expanded="ccForm.enabled"
            >
              <template #summary>
                <el-tag size="small" type="info">{{ ccForm.recipientRules.length }} 条规则</el-tag>
              </template>

              <div v-for="(rule, index) in ccForm.recipientRules" :key="index" class="cc-rule-block">
                <div class="cc-rule-row">
                  <el-select v-model="rule.type" style="width:150px" @change="resetCcRuleValue(rule)">
                    <el-option label="固定用户" value="USER" />
                    <el-option label="角色成员" value="ROLE" />
                    <el-option label="用户组成员" value="GROUP" />
                    <el-option label="组织/部门成员" value="DEPARTMENT" />
                    <el-option label="流程发起人" value="STARTER" />
                    <el-option label="当前办理人" value="CURRENT_ASSIGNEE" />
                    <el-option label="历史办理人" value="HISTORY_APPROVERS" />
                    <el-option label="实体字段用户" value="ENTITY_FIELD" />
                    <el-option label="受控解析器" value="RESOLVER" />
                  </el-select>
                  <UserSelector
                    v-if="rule.type === 'USER'"
                    v-model="rule.values"
                    multiple
                    value-key="code"
                    placeholder="请选择知会用户"
                    title="选择知会用户"
                    style="flex: 1"
                  />
                  <EntitySelector
                    v-else-if="rule.type === 'ROLE' || rule.type === 'GROUP'"
                    :key="rule.type"
                    v-model="rule.values"
                    :entity-type="rule.type"
                    value-key="code"
                    :placeholder="rule.type === 'ROLE' ? '请选择角色' : '请选择用户组'"
                    multiple
                    enabled-only
                    style="flex: 1; min-width: 0"
                  />
                  <OrganizationSelector v-else-if="rule.type === 'DEPARTMENT'" v-model="rule.values" multiple value-key="code" style="flex:1" />
                  <el-input v-else-if="rule.type === 'ENTITY_FIELD'" v-model="rule.fieldCode" style="flex:1" placeholder="实体用户字段编码" />
                  <template v-else-if="rule.type === 'RESOLVER'">
                    <ConfigHelpLabel
                      label="人员接口"
                      help-key="process.personResolver"
                    />
                    <ExtensionCapabilityPicker
                      v-model="rule.resolverCode"
                      capability-type="PERSON_RESOLVER"
                      placeholder="输入名称或编码搜索知会人员接口"
                      :context-params="ccResolverContext"
                      :current-option="ccResolverCurrentOption(rule)"
                      style="flex:1"
                      @selected="option => onCcResolverSelected(rule, option)"
                    />
                  </template>
                  <el-input v-else style="flex:1" :model-value="ccRuleStaticText(rule.type)" disabled />
                  <el-checkbox v-if="rule.type === 'DEPARTMENT'" v-model="rule.includeChildren">含下级</el-checkbox>
                  <el-button type="danger" link aria-label="删除收件人规则" title="删除收件人规则" :disabled="ccForm.recipientRules.length <= 1" @click="removeCcRule(index)">
                    <el-icon><Delete /></el-icon>
                  </el-button>
                </div>
                <div
                  v-if="rule.type === 'RESOLVER'"
                  class="cc-extra-params-editor"
                >
                  <JsonConfigLabel
                    label="extraParams"
                    help-key="process.ccExtraParams"
                  />
                  <el-input
                    v-model="rule.extraParamsText"
                    type="textarea"
                    :rows="2"
                    class="cc-extra-params"
                    placeholder='JSON 对象，例如 {"level": 2}'
                  />
                </div>
              </div>
              <el-button type="primary" link @click="addCcRule"><el-icon><Plus /></el-icon>添加收件人规则</el-button>
              <el-form-item label="知会说明">
                <el-input v-model="ccForm.summary" type="textarea" :rows="2" placeholder="展示在收件人的知会列表中" />
              </el-form-item>
              <el-alert type="info" :closable="false" show-icon :title="ccNaturalSummary" />
            </SettingsSection>
          </template>
          </el-form>
        </SettingsSection>
      </section>

      <!-- ========== 流程动作 ========== -->
      <section v-if="isActionConfigurable && activeTab === 'actions'" class="config-section config-section--actions">
        <FlowActionConfigPanel
          :process-id="processId"
          :scope-type="isSequenceFlow ? 'SEQUENCE_FLOW' : 'NODE'"
          :element-id="element?.id"
          :element-name="element?.businessObject?.name || element?.id"
          :bpmn-type="element?.type"
          :upstream-variables="assignmentVariableOptions"
          @changed="emit('action-changed')"
        />
      </section>

      <!-- ========== 高级配置 ========== -->
      <section v-if="isUserTask && activeTab === 'advanced'" class="config-section">
        <el-form :model="advancedForm" label-width="120px" size="small">
          <SettingsSection
            title="自动跳过"
            description="用户任务到达后按规则或业务接口直接继续流转，不生成待办停留"
            :default-expanded="advancedForm.skipMode !== AUTO_SKIP_MODE.OFF"
          >
            <template #summary>
              <el-tag
                :type="advancedForm.skipMode === AUTO_SKIP_MODE.OFF ? 'info' : 'warning'"
                size="small"
              >
                {{ advancedForm.skipMode === AUTO_SKIP_MODE.ALWAYS
                  ? '始终跳过'
                  : advancedForm.skipMode === AUTO_SKIP_MODE.CONDITIONAL
                    ? '条件跳过'
                    : advancedForm.skipMode === AUTO_SKIP_MODE.INTERFACE
                      ? '接口判定'
                      : '未启用' }}
              </el-tag>
            </template>

            <el-form-item label="跳过方式">
              <template #label>
                <ConfigHelpLabel
                  label="跳过方式"
                  content="始终跳过会直接进入后续流转，不创建待办，也不写入当前节点审批结果或意见。满足条件时跳过，否则正常等待办理，可选择实体字段进行比较、判断为空或不为空。由业务接口判断：选择已注册的 Java 业务接口，返回 true 时跳过，返回 false 时正常创建待办；接口异常会阻止本次流转。"
                />
              </template>
              <el-radio-group
                :model-value="advancedForm.skipMode"
                @update:model-value="onAutoSkipModeChange"
              >
                <el-radio :value="AUTO_SKIP_MODE.OFF">不跳过</el-radio>
                <el-radio :value="AUTO_SKIP_MODE.ALWAYS">始终跳过</el-radio>
                <el-radio :value="AUTO_SKIP_MODE.CONDITIONAL">满足条件时跳过</el-radio>
                <el-radio :value="AUTO_SKIP_MODE.INTERFACE">由业务接口判断</el-radio>
              </el-radio-group>
            </el-form-item>

            <template v-if="advancedForm.skipMode === AUTO_SKIP_MODE.CONDITIONAL">
              <el-alert
                v-if="skipConditionParseWarning"
                type="warning"
                :closable="false"
                show-icon
                class="condition-parse-warning"
              >
                <template #title>当前跳过表达式暂时无法转换为条件组</template>
                <div>{{ skipConditionParseWarning }}</div>
                <el-button type="warning" link @click="resetSkipConditionGroups">
                  清空并改用条件组
                </el-button>
              </el-alert>

              <div v-else class="condition-group-editor">
                <FlowConditionGroupEditor
                  :group="skipConditionRoot"
                  :entity-fields="entityFields"
                  :include-approval-property="false"
                  :operator-options="AUTO_SKIP_OPERATOR_OPTIONS"
                  @change="updateSkipCondition"
                />
              </div>

              <el-form-item label="完整表达式" required class="expression-preview">
                <el-input
                  :model-value="getSkipExpressionPreview()"
                  disabled
                  type="textarea"
                  :rows="2"
                />
              </el-form-item>
            </template>

            <template v-if="advancedForm.skipMode === AUTO_SKIP_MODE.INTERFACE">
              <el-form-item label="判定接口" required>
                <template #label>
                  <ConfigHelpLabel
                    label="判定接口"
                    help-key="process.autoSkipProvider"
                  />
                </template>
                <ExtensionCapabilityPicker
                  v-model="skipDecisionForm.providerCode"
                  capability-type="AUTO_SKIP_DECISION"
                  placeholder="搜索并选择自动跳过判定接口"
                />
              </el-form-item>
              <el-form-item label="接口参数">
                <template #label>
                  <JsonConfigLabel
                    label="接口参数"
                    help-key="process.autoSkipParams"
                  />
                </template>
                <el-input
                  v-model="skipDecisionForm.extraParamsText"
                  type="textarea"
                  :rows="4"
                  placeholder='JSON 对象，例如 {"departmentCodes":["sales"]}'
                />
              </el-form-item>
              <el-form-item label="完整表达式" class="expression-preview">
                <el-input
                  :model-value="skipDecisionExpressionPreview"
                  disabled
                  type="textarea"
                  :rows="2"
                />
              </el-form-item>
              <el-alert
                title="接口返回 true 时自动跳过且不创建待办，返回 false 时正常创建待办；接口异常会阻止本次流转。"
                type="info"
                :closable="false"
                show-icon
              />
            </template>
          </SettingsSection>

          <SettingsSection title="选择节点回退"
            description="回退范围随流程版本发布">
            <template #summary>
              <el-tag size="small" type="info">{{ taskReturnSummary }}</el-tag>
            </template>
            <el-form-item label="退回范围">
              <el-select v-model="taskReturnForm.mode" @change="onTaskReturnModeChange">
                <el-option label="自动" value="HISTORY" :disabled="!taskReturnSupported" />
                <el-option label="仅指定节点" value="FIXED" :disabled="!taskReturnSupported" />
                <el-option label="禁用" value="OFF" />
              </el-select>
            </el-form-item>
            <el-alert v-if="!taskReturnSupported" type="info" :closable="false"
              title="当前节点或所在流程作用域不支持选择回退。" />
            <el-form-item v-if="taskReturnForm.mode === 'FIXED'" label="指定节点" required>
              <el-select v-model="taskReturnForm.targetNodeIds" multiple filterable
                placeholder="选择前序用户任务" @change="markTaskReturnEdited">
                <el-option v-for="option in taskReturnOptions" :key="option.value" v-bind="option" />
              </el-select>
            </el-form-item>
          </SettingsSection>

          <NodeSlaEditor v-model="slaForm"
            :process-config-id="props.processId"
            :sla-policy-options="slaPolicyOptions" :work-calendar-options="workCalendarOptions"
            :entity-fields="entityFields" />

          <SettingsSection
            title="空办理人策略"
            description="设置无可用办理人时的处理方式"
          >
            <EmptyAssigneePolicyEditor v-model="assigneeForm.emptyAssigneeStrategy" embedded />
          </SettingsSection>
        </el-form>
      </section>
      </div>

      <div v-if="activeTab !== 'actions'" class="tab-footer">
        <el-button type="primary" @click="applyNodeConfiguration">应用到画布</el-button>
      </div>
    </div>
  </div>
</template>

<script setup>
import OrganizationSelector from '@/components/OrganizationSelector.vue'
import EntityUserRelationPathSelector from "./EntityUserRelationPathSelector.vue"
import NodeSlaEditor from "./node-config/NodeSlaEditor.vue"
import { withoutSlaManager } from './node-config/slaActions.js'
import {
  TASK_RETURN_PROPERTY, TASK_RETURN_DEFAULT_PROPERTY, readTaskReturnConfiguration, supportsTaskReturnSource,
  taskReturnNodeOptions, taskReturnProperty, validateTaskReturnConfiguration
} from './node-config/taskReturnConfiguration.js'
import { updateBpmnExtensionProperty } from './node-config/bpmnExtensionProperties.js'
import {
  DEFAULT_TASK_PRIORITY,
  TASK_PRIORITY_OPTIONS,
  normalizeTaskPriorityValue,
  resolveNodePriorityConfigValue,
  taskPriorityLabel
} from '@/shared/task-priority'
import { buildSequenceFlowConditionConfig, buildSequenceFlowConditionExpression } from './node-config/sequenceFlowCondition.js'
import { loadProcessConditionFieldOptions } from './node-config/processConditionFields.js'
import { getItemTreeByDictCode } from '@/api/system/dict'

import EmptyAssigneePolicyEditor from "./EmptyAssigneePolicyEditor.vue"
import { ref, computed, watch, onMounted, onBeforeUnmount, toRaw, useId } from 'vue'
import { useRouter } from 'vue-router'
import { Plus, Delete, View } from '@element-plus/icons-vue'
import { getEntityStatusList } from '@/api/entityStatus'
import { deleteStatusMappings, getStatusMappings, saveStatusMappings } from '@/api/entityFlowStatus'
import CalledProcessPicker from './node-config/CalledProcessPicker.vue'
import { isLegacyCaseCall, readCalledProcessConfig, validateCalledProcessConfig, replaceWithCalledProcess } from './node-config/calledProcessConfig'
import request from '@/utils/request'
import { createApprovalConfig } from '@/utils/userTaskDefaults'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  buildNodeScopedMultiInstanceCollection,
  buildNodeScopedMultiInstanceApprovedCountVariable,
  buildMultiInstanceCompletionCondition,
  buildAssigneeConfig,
  ALL_ENABLED_USERS_ASSIGNEE_TYPE,
  buildEntityUserReferenceResolverConfig,
  buildRelativeOrgPositionResolverConfig,
  normalizeMultiInstanceCompletionRate,
  normalizeMultiInstanceNeedAllApprovers,
  normalizeRelativeOrgPositionConfig,
  RELATIVE_POSITION_SUBJECT_LABELS,
  MULTI_INSTANCE_DECISION_COUNTERSIGN,
  buildUserTaskReferenceOptions,
  getNodeTypeDescription,
  getNodeTypeTag,
  getNodeTypeText,
  getProcessConditionFieldCode,
  getProcessConditionFieldType,
  MAX_NODE_REFERENCE_DEPTH,
  NODE_REFERENCE_ASSIGNEE_TYPE,
  ENTITY_USER_REFERENCE_ASSIGNEE_TYPE,
  ENTITY_USER_REFERENCE_RESOLVER_CODE,
  ENTITY_USER_REFERENCE_RESOLVER_DISPLAY_NAME,
  RELATIVE_ORG_POSITION_ASSIGNEE_TYPE,
  RELATIVE_ORG_POSITION_RESOLVER_CODE,
  normalizeDesignerAssigneeConfig,
  normalizeEntityUserReferenceConfig,
  normalizeNodeOperationPermissions,
  normalizeNodeReferenceAssigneeConfig,
  isEntityUserReferenceField,
  relativeOrgPositionSummary,
  validateRelativeOrgPositionConfig,
  validateEmptyAssigneeStrategy,
  validateNodeReferenceChain
} from '@/shared/process-config'
import EntitySelector from '@/components/EntitySelector.vue'
import GroupTagConfigDialog from './node-config/GroupTagConfigDialog.vue'
import { hasGroupTagFilter, projectGroupTagAssignment, GROUP_TAG_RESOLVER_CODE } from '@/shared/group-member-tags'
import FlowActionConfigPanel from '@/components/FlowActionConfigPanel.vue'
import { assignmentUpstreamVariables } from '@/shared/entity-field-assignment'
import FlowConditionGroupEditor from '@/components/FlowConditionGroupEditor.vue'
import ExtensionCapabilityPicker from '@/components/ExtensionCapabilityPicker.vue'
import ConfigHelpLabel from '@/components/ConfigHelpLabel.vue'
import { getConfigFieldHelp } from '@/shared/config-field-help'
import NodeOperationPermissions from '@/components/NodeOperationPermissions.vue'
import SettingsSection from '@/components/SettingsSection.vue'
import UserSelector from '@/components/UserSelector.vue'
import JsonConfigLabel from '@/components/JsonConfigLabel.vue'
import NextApproverConfigEditor from '@/components/NextApproverConfigEditor.vue'
import {
  canDeferMultiInstanceAssignmentToNextApprover,
  createNextApproverSelectionConfig,
  normalizeUserKeys,
  validateNextApproverSelectionConfig
} from '@flow/workflow-core/next-approver'
import { parseJsonConfig } from '@/utils/jsonConfig'
import {
  getOrganizationBusinessLevels,
  getProcessDesignPositionPage,
  getProcessDesignPositionsByCodes,
  previewRelativePosition
} from '@/api/system/position'
import {
  buildFlowConditionExpression,
  createFlowConditionGroup,
  hasSelectionRoutingCondition,
  parseFlowConditionConfig,
  parseFlowConditionExpression,
  serializeFlowConditionConfig
} from '@flow/workflow-core/utils/flowConditionGroups'
import {
  DEFAULT_NODE_FORM_VALUE,
  buildNodeFormPersistencePlan,
  isNodeFormInitializationCurrent,
  resolveNodeFormSelection
} from './nodeFormBindingModel.js'
import {
  AUTO_SKIP_MODE,
  AUTO_SKIP_OPERATOR_OPTIONS,
  buildAutoSkipDecisionConfig,
  buildAutoSkipDecisionExpression,
  buildAutoSkipExpression,
  createAutoSkipForm,
  parseAutoSkipDecisionConfig,
  resolveAutoSkipConditionRoot,
  serializeAutoSkipForm,
  transitionAutoSkipMode,
  validateAutoSkipExpression
} from '@/shared/node-auto-skip'
import { validateApprovalOptionActionCodes } from '@flow/workflow-core/workflow-operation-guards'

const router = useRouter()

const props = defineProps({
  element: { type: Object, required: true },
  processId: { type: String, default: '' },
  // 流程基本信息中的默认待办优先级，用于节点“继承流程默认”选项的回显与兜底。
  processDefaultPriority: { type: Number, default: DEFAULT_TASK_PRIORITY }
})

const emit = defineEmits(['save', 'update-status-mapping', 'action-changed'])
const activeTab = ref('basic')
const nodeTypeDescription = computed(() => getNodeTypeDescription(props.element?.type))
// 继承标记：使用显式哨兵而非空字符串，避免 el-select 把空值当未选择显示“请选择”。
const TASK_PRIORITY_INHERIT = 'INHERIT'
const taskPriorityForm = ref({ value: TASK_PRIORITY_INHERIT })
const processDefaultPriorityLabel = computed(() => taskPriorityLabel(props.processDefaultPriority))

// ========== 节点类型判断 ==========
// 自动跳过只对具备人工待办语义的 UserTask 开放，其他节点不展示也不写入该配置。
const isUserTask = computed(() => props.element?.type === 'bpmn:UserTask')
const isServiceTask = computed(() => props.element?.type === 'bpmn:ServiceTask')
const isSendTask = computed(() => props.element?.type === 'bpmn:SendTask')
const isCcConfigurable = computed(() => isUserTask.value || isServiceTask.value || isSendTask.value)
const isReceiveTask = computed(() => props.element?.type === 'bpmn:ReceiveTask')
const isManualTask = computed(() => props.element?.type === 'bpmn:ManualTask')
const isBusinessRuleTask = computed(() => props.element?.type === 'bpmn:BusinessRuleTask')
const isScriptTask = computed(() => props.element?.type === 'bpmn:ScriptTask')

const isCallActivity = computed(() => props.element?.type === 'bpmn:CallActivity')
const isSubProcess = computed(() => props.element?.type === 'bpmn:SubProcess')
const isTask = computed(() => props.element?.type?.includes('Task') || props.element?.type?.includes('Activity'))
const isSequenceFlow = computed(() => props.element?.type === 'bpmn:SequenceFlow')
// 这些类型的首组由专属配置占用，基本配置仅在自身是首组时默认展开。
const hasTypeSpecificCommonSection = computed(() => [
  isSequenceFlow, isUserTask, isServiceTask, isSendTask, isReceiveTask,
  isManualTask, isBusinessRuleTask, isSubProcess, isCallActivity
].some(isType => isType.value))
const supportsNodeCode = computed(() => props.element?.businessObject?.$instanceOf('bpmn:FlowNode'))
const isActionConfigurable = computed(() => Boolean(props.element?.id) && props.element?.type !== 'bpmn:Process')
const isGateway = computed(() => props.element?.type?.includes('Gateway'))

// 字段类型标签
function getFieldTypeLabel(type) {
  const typeMap = {
    'string': '文本',
    'number': '数字',
    'date': '日期',
    'datetime': '日期时间',
    'select': '选择（下拉单选）',
    'select_multiple': '选择（下拉多选）',
    'radio': '选择（单选框）',
    'checkbox': '选择（复选框）',
    'textarea': '多行文本',
    'file': '文件',
    'user': '用户选择',
    'dept': '部门选择'
  }
  return typeMap[type] || type
}

// 跳转到表单设计
function goToFormDesign() {
  ElMessage.info('请前往实体设计页面配置表单')
}

function getNamePlaceholder() {
  if (isUserTask.value) return '如：经理审批'
  if (isServiceTask.value) return '如：自动审核'
  if (isSendTask.value) return '如：发送通知'
  if (isReceiveTask.value) return '如：等待回调'
  if (isManualTask.value) return '如：打印文件'
  if (isBusinessRuleTask.value) return '如：风险评级'
  if (isScriptTask.value) return '如：数据计算'
  if (isCallActivity.value) return '如：调用盖章流程'
  return '请输入节点名称'
}

const servicePlaceholder = computed(() => {
  const map = {
    class: 'com.workflow.delegate.DemoJavaDelegate',
    expression: "${demoExpressionService.execute('pending')}",
    delegateExpression: '${demoServiceTask}',
    rest: 'http://localhost:8080/api/demo/hello?name=${userId}'
  }
  return map[serviceForm.value.implementationType] || ''
})

// 服务任务各实现类型的默认示例
const SERVICE_EXAMPLES = {
  class: 'com.workflow.delegate.DemoJavaDelegate',
  expression: "${demoExpressionService.execute('pending')}",
  delegateExpression: '${demoServiceTask}',
  rest: 'http://localhost:8080/api/demo/hello?name=${userId}'
}

// ========== 表单数据 ==========
const basicForm = ref({ id: '', name: '', code: '', documentation: '' })
const nextApproverConfigEditorRef = ref()

function createRelativePositionForm(value = {}) {
  const normalized = normalizeRelativeOrgPositionConfig(value)
  return {
    ...normalized,
    assignmentMode: 'CANDIDATE',
    multipleMatchPolicy: 'ALL',
    hierarchy: { ...normalized.hierarchy }
  }
}

const assigneeForm = ref({
  emptyAssigneeStrategy: {
    policy: 'INHERIT',
    fallbackUser: '',
    fallbackGroup: '',
    maxRetries: 3,
    initialDelaySeconds: 60,
    backoffMultiplier: 2,
    responsibilityOwner: ''
  },
  allowTransfer: false,
  allowAddSign: false,
  allowTerminate: true,
  allowWithdraw: false,
  candidateUsers: '',
  candidateGroups: '',
  candidateUserIds: [],
  candidateGroupIds: [],
  candidateRoleIds: [],
  handlingMode: 'CLAIM',
  multiInstanceCompletionRate: 100,
  multiInstanceNeedAllApprovers: true,
  assigneeType: 'user',
  referencedNodeId: '',
  referencedNodeName: '',
  resolverCode: '',
  resolverDisplayName: '',
  assignmentMode: '',
  extraParams: {},
  extraParamsText: '{}',
  interfaceType: 'resolver',
  interfaceName: '',
  interfaceMethod: 'selectAssignee',
  interfaceParams: '',
  restMethod: 'POST',
  resultMapping: 'assignee',
  groupTags: {},
  entityUserReference: normalizeEntityUserReferenceConfig(),
  relativePosition: createRelativePositionForm(),
  nextApproverSelection: createNextApproverSelectionConfig()
})
const referenceOptionsRevision = ref(0)
const assignmentVariableOptions = computed(() => {
  // BPMN 扩展属性由命令栈修改，沿用节点候选的版本触发重新计算。
  void referenceOptionsRevision.value
  return isSequenceFlow.value
    ? assignmentUpstreamVariables(toRaw(props.element.businessObject), getExtensionProperties)
    : []
})
const referencedUserTaskOptions = computed(() => {
  // elementRegistry 不是响应式对象；命令栈版本用于让新增、删除、改名和撤销后重新枚举。
  void referenceOptionsRevision.value
  return getCurrentUserTaskReferenceOptions()
})
const relativePositionPredecessorOptions = computed(() => {
  void referenceOptionsRevision.value
  const current = toRaw(props.element?.businessObject)
  const elements = getProcessBpmnElements()
  const byId = new Map(elements.map(element => [element.id, toRaw(element.businessObject)]))
  return buildUserTaskReferenceOptions(elements, current?.id)
    .filter(option => isRequiredRelativePositionPredecessor(current, byId.get(option.nodeId)))
})
let referenceOptionsEventBus = null
const refreshReferenceOptions = () => {
  referenceOptionsRevision.value += 1
}
function bindReferenceOptionsEventBus(modeler) {
  if (referenceOptionsEventBus?.off) {
    referenceOptionsEventBus.off('commandStack.changed', refreshReferenceOptions)
  }
  referenceOptionsEventBus = null
  try {
    referenceOptionsEventBus = modeler?.get?.('eventBus') || null
    referenceOptionsEventBus?.on?.(
      'commandStack.changed',
      refreshReferenceOptions
    )
  } catch {
    referenceOptionsEventBus = null
  }
  refreshReferenceOptions()
}
watch(
  () => props.element?._modeler,
  modeler => bindReferenceOptionsEventBus(modeler),
  { immediate: true }
)
onBeforeUnmount(() => bindReferenceOptionsEventBus(null))
const isMultiInstance = computed(() => assigneeForm.value.handlingMode !== 'CLAIM')
const SEQUENTIAL_ASSIGNEE_TYPES = ['user', 'interface']
const handlingModeDescription = computed(() => ({
  CLAIM: '一人直接办理，多人共享一个任务，任意一人即可办理。',
  SEQUENTIAL: '按固定人员列表或人员接口返回的顺序依次办理，全部通过后继续，任一人驳回即结束本节点。',
  COUNTERSIGN: '所有人员同时收到各自的任务，按通过率和等待规则决定结果。'
})[assigneeForm.value.handlingMode])

const assigneeResolverContext = computed(() => ({
  usage: isMultiInstance.value
    ? 'MULTI_INSTANCE'
    : 'ASSIGNEE'
}))
const assigneeResolverCurrentOption = computed(() => {
  if (!assigneeForm.value.resolverCode) return null
  return {
    key: assigneeForm.value.resolverCode,
    displayName:
      assigneeForm.value.resolverDisplayName
      || assigneeForm.value.resolverCode
  }
})
const canLeaveMultiInstanceAssignmentEmpty = computed(() =>
  isMultiInstance.value
  && canDeferMultiInstanceAssignmentToNextApprover(
    assigneeForm.value.nextApproverSelection
  )
)
const groupTagDialogVisible = ref(false)
const relativePositionDialogVisible = ref(false)
const relativePositionDraft = ref(createRelativePositionForm())
const relativePositionDataSource = {
  async list(params) {
    const page = await getProcessDesignPositionPage(params)
    return { ...page, records: page.records.map(toPositionSelectionRecord) }
  },
  async batch(codes) {
    const records = await getProcessDesignPositionsByCodes(codes)
    return records.map(toPositionSelectionRecord)
  }
}
const organizationBusinessLevels = ref([])
const relativePositionSampleUserId = ref('')
const relativePositionPreviewLoading = ref(false)
const relativePositionPreviewResult = ref(null)
const relativePositionPreviewError = ref('')
let relativePositionPreviewVersion = 0
const selectedOrganizationBusinessLevel = computed(() =>
  organizationBusinessLevels.value.find(level =>
    level.code === relativePositionDraft.value.hierarchy.businessLevelCode
  )
)
const relativePositionSummaryText = computed(() => relativeOrgPositionSummary(
  relativePositionDraft.value,
  {
    businessLevelName: selectedOrganizationBusinessLevel.value?.name
  }
))
const relativePositionPreviewTitle = computed(() => {
  const result = relativePositionPreviewResult.value
  if (!result) return ''
  const holders = Array.isArray(result.holders) ? result.holders : []
  return holders.length
    ? `试算成功：解析到 ${holders.length} 名任职人（${result.resultCode || 'RESOLVED'}）`
    : `未解析到任职人（${result.resultCode || 'EMPTY'}）`
})
const serviceForm = ref({ implementationType: 'class', implementation: '', resultVariable: '' })

// REST接口配置
const restForm = ref({
  method: 'POST',
  url: '',
  contentType: 'application/json',
  headers: '',
  body: '',
  queryParams: '',
  timeout: 30,
  retryCount: 0,
  errorHandling: 'throw',
  resultMapping: ''
})
const sendForm = ref({ channels: ['message'], to: '', subject: '', content: '', templateKey: '' })
const receiveForm = ref({ messageRef: '', hasTimeout: false, timeout: 30, timeoutUnit: 'MINUTE', timeoutAction: 'error' })
const manualForm = ref({ description: '', completionCriteria: '', responsible: '', estimatedHours: 0 })
const ruleForm = ref({ decisionRef: '', inputVariables: '', resultVariable: '', mapDecisionResult: true })

const callForm = ref(readCalledProcessConfig())
const legacyCaseCall = computed(() => isLegacyCaseCall(callForm.value))
const callParameterHelpId = useId()
const subProcessSource = ref('embedded')

const conditionForm = ref({ type: '', expression: '' })
const conditionInterfaceForm = ref({ providerCode: '', extraParamsText: '{}' })
const conditionRoot = ref(createFlowConditionGroup())
const conditionParseWarning = ref('')
const staleConditionConfig = ref(false)
const skipConditionRoot = ref(createFlowConditionGroup())
const skipConditionParseWarning = ref('')
const skipConditionOriginalExpression = ref('')
const skipConditionDirty = ref(false)
const skipDecisionForm = ref({ providerCode: '', extraParamsText: '{}' })
const skipDecisionExpressionPreview = computed(() => {
  try {
    return buildAutoSkipDecisionExpression(props.element?.id || basicForm.value.id)
  } catch {
    return ''
  }
})

// 实体字段列表
const entityFields = ref([])
const entityUserReferenceFieldOptions = computed(() =>
  entityFields.value.filter(isEntityUserReferenceField)
)
const relativePositionUserFields = computed(() => entityUserReferenceFieldOptions.value
  .filter(field => String(field.fieldType).toUpperCase() !== 'MULTI_REFERENCE'))
const selectedEntityUserReferenceField = computed(() =>
  entityUserReferenceFieldOptions.value.find(field =>
    field.fieldCode === assigneeForm.value.entityUserReference?.fieldCode)
)

// 路径基数以服务端逐跳校验结果为准，V1 未编辑配置仍保留原字段语义。
const entityUserPathState = ref({ valid: false, loading: false, multiple: false })
const entityUserReferenceMultiple = computed(() => assigneeForm.value.entityUserReference?.schemaVersion === 2
  ? entityUserPathState.value.multiple
  : selectedEntityUserReferenceField.value?.fieldType === 'MULTI_REFERENCE')

// 连线状态配置表单
const statusForm = ref({
  sourceNodeId: '',
  sourceNodeName: '',
  targetNodeId: '',
  targetNodeName: '',
  entityStatusCode: '',
  conditionExpression: '',
  description: ''
})

// 实体预定义的状态列表
const entityStatusList = ref([])

// 当前选中的状态名称
const selectedStatusName = computed(() => {
  const status = entityStatusList.value.find(s => s.statusCode === statusForm.value.entityStatusCode)
  return status?.statusName || ''
})
const hasCondition = ref(false)
const sourceNodeApprovalOptions = ref([])

const formConfig = ref({ 
  entityFormId: DEFAULT_NODE_FORM_VALUE,
  entityFormIds: [],
  isReadonly: false,
  entityCode: ''
})
const legacyFormKey = ref('')
const unresolvedNodeFormBinding = ref(null)
const nodeFormSelectionDirty = ref(false)
const nodeFormInitializing = ref(false)
let nodeFormInitializationSequence = 0
const advancedForm = ref(createAutoSkipForm())
const taskReturnForm = ref(readTaskReturnConfiguration())
const taskReturnEdited = ref(false)
const taskReturnSupported = computed(() =>
  supportsTaskReturnSource(toRaw(props.element)?.businessObject, isMultiInstance.value))
const taskReturnOptions = computed(() =>
  taskReturnNodeOptions(toRaw(props.element)?.businessObject, isMultiInstance.value))
const taskReturnSummary = computed(() => {
  if (!taskReturnSupported.value) return '不适用'
  const label = { HISTORY: '自动', FIXED: '仅指定节点', OFF: '禁用' }[taskReturnForm.value.mode]
  return taskReturnForm.value.explicit ? label : `${label}（默认）`
})

function markTaskReturnEdited() {
  taskReturnForm.value.explicit = true
  taskReturnEdited.value = true
}

function onTaskReturnModeChange(mode) {
  if (mode !== 'FIXED') taskReturnForm.value.targetNodeIds = []
  markTaskReturnEdited()
}
const createSlaForm = () => ({
  escalationSteps: [],
  enabled: false,
  policyCode: '',
  calendarSource: 'SYSTEM_DEFAULT',
  calendarCode: '',
  processCalendarCode: '',
  businessFieldCode: ''
})
const slaForm = ref(createSlaForm())
const slaPolicyOptions = ref([])
const workCalendarOptions = ref([])

const ccResolverContext = { usage: 'CC' }
const createCcRule = () => ({
  type: 'USER',
  values: [],
  includeChildren: false,
  fieldCode: '',
  resolverCode: '',
  extraParams: {},
  extraParamsText: '{}',
  resolverDisplayName: ''
})
const ccForm = ref({
  enabled: false,
  timings: ['TASK_COMPLETE'],
  channels: ['IN_APP'],
  includeOperator: false,
  allowManualCc: true,
  recipientRules: [createCcRule()],
  summary: ''
})

// 审批配置
const approvalForm = ref(createApprovalConfig())
const APPROVAL_COMMENT_CHOICE = 'comment'
const APPROVAL_FIELD_CHOICE_PREFIX = 'field:'
const approvalFieldOptions = computed(() => entityFields.value
  .filter(field => field.fieldCode)
  .map(field => ({ fieldCode: field.fieldCode, label: field.fieldLabel || field.fieldName || field.fieldCode })))

/** 给统一选择器区分审批意见与实体字段，包括编码为 comment 的实体字段。 */
function approvalRequiredSelection(option) {
  const fields = option.requiredFieldCodes.map(code => APPROVAL_FIELD_CHOICE_PREFIX + code)
  return option.showComment !== false && option.remarkRequired === true
    ? [APPROVAL_COMMENT_CHOICE, ...fields] : fields
}

/** 写回当前审批项。选择审批意见时同时显示输入框，实体字段仍保存业务字段编码。 */
function setApprovalRequiredSelection(option, choices) {
  option.requiredFieldCodes = choices.filter(choice => choice.startsWith(APPROVAL_FIELD_CHOICE_PREFIX))
    .map(choice => choice.slice(APPROVAL_FIELD_CHOICE_PREFIX.length))
  option.remarkRequired = choices.includes(APPROVAL_COMMENT_CHOICE)
  if (option.remarkRequired) option.showComment = true
}

function toggleApprovalComment(option) {
  option.showComment = option.showComment === false
  // 隐藏意见输入框时同步撤销该项的必填选择，避免显示与校验配置冲突。
  if (!option.showComment) option.remarkRequired = false
}

function addApprovalOption() {
  approvalForm.value.options.push({ value: '', label: '', type: 'primary', showComment: true, remarkRequired: false, requiredFieldCodes: [] })
}

async function removeApprovalOption(index) {
  if (approvalForm.value.options.length <= 1) return
  try {
    await ElMessageBox.confirm(
      '删除后，运行时审批人将不能再选择该结果。确认删除吗？',
      '删除审批选项',
      {
        type: 'warning',
        confirmButtonText: '确认删除',
        cancelButtonText: '取消'
      }
    )
    approvalForm.value.options.splice(index, 1)
  } catch {
    // 用户取消
  }
}

// 组、角色选项

function addCcRule() {
  ccForm.value.recipientRules.push(createCcRule())
}

function removeCcRule(index) {
  if (ccForm.value.recipientRules.length > 1) {
    ccForm.value.recipientRules.splice(index, 1)
  }
}

function resetCcRuleValue(rule) {
  rule.values = []
  rule.fieldCode = ''
  rule.resolverCode = ''
  rule.extraParams = {}
  rule.extraParamsText = '{}'
  rule.resolverDisplayName = ''
}

function ccResolverCurrentOption(rule) {
  if (!rule.resolverCode) return null
  return {
    key: rule.resolverCode,
    displayName: rule.resolverDisplayName || rule.resolverCode
  }
}

function onCcResolverSelected(rule, option) {
  rule.resolverDisplayName = option?.displayName || ''
}

function normalizeCcRulesForSave() {
  return ccForm.value.recipientRules.map((rule, index) => {
    let extraParams = {}
    if (rule.type === 'RESOLVER') {
      if (!rule.resolverCode) {
        throw new Error(`第 ${index + 1} 条知会规则请选择人员接口`)
      }
      try {
        extraParams = rule.extraParamsText?.trim()
          ? JSON.parse(rule.extraParamsText)
          : {}
      } catch {
        throw new Error(`第 ${index + 1} 条知会规则的 extraParams 不是合法 JSON`)
      }
      if (!extraParams || Array.isArray(extraParams) || typeof extraParams !== 'object') {
        throw new Error(`第 ${index + 1} 条知会规则的 extraParams 必须是 JSON 对象`)
      }
    }
    return {
      type: rule.type,
      values: Array.isArray(rule.values) ? rule.values : [],
      includeChildren: rule.includeChildren === true,
      fieldCode: rule.fieldCode || '',
      resolverCode: rule.resolverCode || '',
      extraParams
    }
  })
}

function ccRuleStaticText(type) {
  return {
    STARTER: '流程发起人',
    CURRENT_ASSIGNEE: '当前任务办理人',
    HISTORY_APPROVERS: '流程历史办理人'
  }[type] || '无需额外参数'
}

const ccNaturalSummary = computed(() => {
  if (!ccForm.value.enabled) return '当前节点未启用知会'
  const timingMap = {
    TASK_CREATE: '任务创建时',
    TASK_COMPLETE: '任务完成时',
    EXPLICIT: '执行到本知会节点时'
  }
  const ruleMap = {
    USER: '固定用户',
    ROLE: '所选角色成员',
    GROUP: '所选用户组成员',
    DEPARTMENT: '所选组织/部门成员',
    STARTER: '流程发起人',
    CURRENT_ASSIGNEE: '当前办理人',
    HISTORY_APPROVERS: '历史办理人',
    ENTITY_FIELD: '实体字段中的用户',
    RESOLVER: '受控人员解析器结果'
  }
  const timings = ccForm.value.timings.map(item => timingMap[item] || item).join('、')
  const recipients = ccForm.value.recipientRules.map(item => ruleMap[item.type] || item.type).join('、')
  return `${timings}，知会 ${recipients || '未配置收件人'}；通知异步发送，不阻塞流程`
})

// 实体表单选项
const entityFormOptions = ref([])
const defaultEntityForm = computed(() =>
  entityFormOptions.value.find(form =>
    form?.isDefault === true || form?.isDefault === 1 || form?.isDefault === '1')
  || null
)
const selectedEntityForm = computed(() => {
  if (formConfig.value.entityFormId === DEFAULT_NODE_FORM_VALUE) {
    return defaultEntityForm.value
  }
  return entityFormOptions.value.find(form =>
    String(form?.id || '') === String(formConfig.value.entityFormId || '')) || null
})
const hasResolvedEntityFormSelection = computed(() =>
  Boolean(selectedEntityForm.value) && !unresolvedNodeFormBinding.value
)
function formatNodeFormOptionLabel(form) {
  return form.formKey ? `${form.formName} (${form.formKey})` : form.formName
}

const defaultEntityFormOptionLabel = computed(() => defaultEntityForm.value
  ? `使用实体默认表单（${formatNodeFormOptionLabel(defaultEntityForm.value)}）`
  : '使用实体默认表单（尚未设置默认表单）'
)
const unresolvedNodeFormBindingOptionLabel = computed(() => {
  const binding = unresolvedNodeFormBinding.value
  if (!binding) return ''
  return binding.kind === 'formKey'
    ? `历史表单 Key：${binding.value}`
    : `已失效实体表单：${binding.value}`
})
const unresolvedNodeFormBindingMessage = computed(() => {
  const binding = unresolvedNodeFormBinding.value
  if (!binding) return ''
  return binding.kind === 'formKey'
    ? `flowable:formKey “${binding.value}” 无法匹配当前实体的任何表单`
    : `原实体表单 ID “${binding.value}” 已不在当前实体的可用表单中`
})

/** 职务编码在目录中唯一，同时用作单选回显标识和流程保存值。 */
function toPositionSelectionRecord(position) {
  return {
    id: position.positionCode,
    code: position.positionCode,
    name: position.positionName,
    entityType: 'POSITION',
    status: '0'
  }
}

/** 流程设计辅助选项只依赖设计权限。 */
async function loadOrganizationBusinessLevels() {
  try {
    const levels = await getOrganizationBusinessLevels()
    const items = Array.isArray(levels) ? levels : levels?.records || levels?.list || []
    organizationBusinessLevels.value = items.map(item => ({
      ...item,
      code: item.code || item.businessLevelCode || item.dictValue,
      name: item.name || item.businessLevelName || item.dictLabel || item.code
    })).filter(item => item.code)
  } catch (error) {
    console.error('加载组织业务层级失败:', error)
    organizationBusinessLevels.value = []
  }
}

/** 每次打开时拷贝当前规则；取消后，编辑和试算都不会影响节点配置。 */
function openRelativePositionDialog() {
  relativePositionDraft.value = createRelativePositionForm(assigneeForm.value.relativePosition)
  relativePositionSampleUserId.value = ''
  clearRelativePositionPreview()
  relativePositionDialogVisible.value = true
}

function confirmRelativePositionConfig() {
  assigneeForm.value.relativePosition = relativePositionDraft.value
  relativePositionDialogVisible.value = false
}

/** 换来源时移除先前字段或节点，避免把失效引用写入同一个解析器。 */
function onRelativePositionSubjectChange(subject) {
  assigneeForm.value.relativePosition = createRelativePositionForm({
    ...assigneeForm.value.relativePosition,
    subject,
    entityCode: boundEntity.value?.entityCode,
    fieldCode: '',
    sourceNodeId: ''
  })
}

function clearRelativePositionPreview() {
  relativePositionPreviewVersion += 1
  relativePositionPreviewLoading.value = false
  relativePositionPreviewResult.value = null
  relativePositionPreviewError.value = ''
}

function onRelativePositionAnchorChanged(anchor) {
  relativePositionDraft.value.hierarchy.eligibleUnitTypes = [
    anchor === 'ORGANIZATION' ? 'org' : 'dept'
  ]
  clearRelativePositionPreview()
}

/** 切换查找模式时只初始化该模式字段，避免把上一个模式的参数持久化。 */
function onRelativeHierarchyModeChanged(mode) {
  const hierarchy = { mode }
  if (mode === 'FIXED_ANCESTOR') {
    hierarchy.ancestorHops = 1
  } else if (mode === 'NEAREST_WITH_HOLDER') {
    hierarchy.startLevel = 0
    hierarchy.maxHops = 16
    hierarchy.eligibleUnitTypes = [
      relativePositionDraft.value.anchor === 'ORGANIZATION' ? 'org' : 'dept'
    ]
  } else if (mode === 'BUSINESS_LEVEL') {
    hierarchy.businessLevelCode = ''
  }
  relativePositionDraft.value.hierarchy = hierarchy
  clearRelativePositionPreview()
}

function previewUnitLabel(unit) {
  return unit?.name || unit?.orgName || unit?.displayPath || unit?.id || '-'
}

/** 试算使用与发布和运行时相同的 canonical extraParams。 */
async function runRelativePositionPreview() {
  if (!relativePositionSampleUserId.value) {
    ElMessage.warning('请选择样例用户')
    return
  }
  const validation = validateRelativeOrgPositionConfig(
    relativePositionDraft.value,
    { isMultiInstance: isMultiInstance.value }
  )
  if (!validation.valid) {
    ElMessage.warning(validation.message)
    return
  }
  clearRelativePositionPreview()
  relativePositionPreviewLoading.value = true
  // 配置变化或关闭弹窗后，忽略此前的试算响应。
  const version = relativePositionPreviewVersion
  try {
    const resolverConfig = buildRelativeOrgPositionResolverConfig(relativePositionDraft.value)
    const result = await previewRelativePosition({
      sampleUserId: relativePositionSampleUserId.value,
      config: resolverConfig.extraParams
    })
    if (version === relativePositionPreviewVersion) relativePositionPreviewResult.value = result
  } catch (error) {
    if (version === relativePositionPreviewVersion) {
      relativePositionPreviewError.value = error?.message || '相对组织职务试算失败，请重试'
    }
  } finally {
    if (version === relativePositionPreviewVersion) relativePositionPreviewLoading.value = false
  }
}

// 绑定的实体信息
const boundEntity = ref(null)
const ENTITY_NOT_BOUND_MESSAGE = '该流程未绑定实体'
const entityFormsLoading = ref(false)
let entityFormsLoadingProcessId = ''
let entityFormsLoadingPromise = null
let entityFormsLoadedProcessId = ''

function isEntityNotBoundError(error) {
  const messages = [
    error?.message,
    error?.source?.message,
    error?.source?.msg,
    error?.response?.data?.message,
    error?.response?.data?.msg
  ]
  return messages.some(message => String(message || '').includes(ENTITY_NOT_BOUND_MESSAGE))
}

function resetEntityFormsState() {
  boundEntity.value = null
  entityFormOptions.value = []
  entityFormsLoadedProcessId = ''
}

// 加载流程绑定的实体及表单列表
async function loadEntityForms() {
  const processId = String(props.processId || '').trim()
  if (!processId) {
    resetEntityFormsState()
    return
  }

  if (entityFormsLoadedProcessId === processId) {
    return
  }

  if (entityFormsLoadingPromise && entityFormsLoadingProcessId === processId) {
    return entityFormsLoadingPromise
  }

  entityFormsLoading.value = true
  const loadingPromise = (async () => {
    let entityRes
    try {
      entityRes = await request.get(`/entity/process/${processId}`, { silentError: true })
    } catch (error) {
      if (String(props.processId || '').trim() !== processId) return
      resetEntityFormsState()
      if (isEntityNotBoundError(error)) {
        entityFormsLoadedProcessId = processId
        return
      }
      console.error('加载流程绑定实体失败:', error)
      ElMessage.error(`加载流程绑定实体失败: ${error.message || '未知错误'}`)
      return
    }

    if (String(props.processId || '').trim() !== processId) return
    if (!entityRes?.id) {
      resetEntityFormsState()
      entityFormsLoadedProcessId = processId
      return
    }

    boundEntity.value = entityRes
    entityFormOptions.value = []

    try {
      const formsRes = await request.get(`/entity-form/entity/${entityRes.id}`, { silentError: true })
      if (String(props.processId || '').trim() === processId) {
        entityFormOptions.value = Array.isArray(formsRes) ? formsRes : []
        entityFormsLoadedProcessId = processId
      }
    } catch (error) {
      if (String(props.processId || '').trim() !== processId) return
      entityFormOptions.value = []
      console.error('加载实体表单列表失败:', error)
      ElMessage.error(`加载实体表单列表失败: ${error.message || '未知错误'}`)
    }
  })()

  entityFormsLoadingProcessId = processId
  entityFormsLoadingPromise = loadingPromise

  try {
    return await loadingPromise
  } finally {
    if (entityFormsLoadingPromise === loadingPromise) {
      entityFormsLoadingProcessId = ''
      entityFormsLoadingPromise = null
      entityFormsLoading.value = false
    }
  }
}

// 在组件挂载时加载数据
onMounted(() => {
  loadOrganizationBusinessLevels()
  loadEntityFields()
  loadSlaOptions()
})

// 监听 processId 变化，当流程ID传入后加载实体表单
watch(() => props.processId, (newProcessId) => {
  // 流程切换先清空旧绑定；实体字段统一等新 boundEntity 到达后再加载。
  resetEntityFormsState()
  entityFields.value = []
  if (newProcessId) {
    console.log('processId 变化，重新加载实体表单:', newProcessId)
    loadEntityForms()
  }
}, { immediate: true })

// ========== 监听和初始化 ==========
watch(() => props.element, (newElement) => {
  // 切换节点时重置activeTab为basic
  activeTab.value = 'basic'
}, { immediate: true })

// 用户选择器直接使用 username 作为流程配置值
function getUserIdsFromUsernames(usernames) {
  if (!usernames) return []
  return usernames.split(',')
    .map(username => username.trim())
    .filter(Boolean)
}

// BPMN 候选组字段同时存储用户组和带 ROLE_ 前缀的角色，选择器直接回显业务编码。
function getGroupIdsFromCodes(codes) {
  return getUserIdsFromUsernames(codes).filter(code => !code.startsWith('ROLE_'))
}

function getRoleIdsFromCodes(codes) {
  return getUserIdsFromUsernames(codes)
    .filter(code => code.startsWith('ROLE_'))
    .map(code => code.slice('ROLE_'.length))
    .filter(Boolean)
}

watch([() => props.element, () => props.processId], async ([newElement]) => {
  groupTagDialogVisible.value = false
  relativePositionDialogVisible.value = false
  clearRelativePositionPreview()
  const initializationSequence = ++nodeFormInitializationSequence
  const initializationElementId = String(newElement?.id || newElement?.businessObject?.id || '')
  const initializationProcessId = String(props.processId || '').trim()
  const initializationIsUserTask = newElement?.type === 'bpmn:UserTask'
  if (!initializationIsUserTask) nodeFormInitializing.value = false
  if (newElement?.businessObject) {
    const bo = toRaw(newElement).businessObject
    const extProps = getExtensionProperties(bo)
    const defaultReturnMode = taskReturnProperty(bo.$parent, TASK_RETURN_DEFAULT_PROPERTY) === 'HISTORY' ? 'HISTORY' : 'OFF'
    taskReturnEdited.value = false
    try {
      taskReturnForm.value = readTaskReturnConfiguration(taskReturnProperty(bo, TASK_RETURN_PROPERTY), defaultReturnMode)
    } catch {
      taskReturnForm.value = readTaskReturnConfiguration(null, defaultReturnMode)
      ElMessage.warning('回退配置无法读取，请重新选择退回范围')
    }
    
    console.log('加载节点配置:', bo.id, bo.name, '扩展属性:', extProps)
    
    basicForm.value = {
      id: bo.id || '', name: bo.name || '', code: extProps.nodeCode || '', documentation: bo.documentation?.[0]?.text || ''
    }
    // 节点上的 flowable:priority 先归并到标准档位回显；空值才视为继承流程默认。
    const rawPriority = bo.priority ?? bo.$attrs?.['flowable:priority'] ?? ''
    taskPriorityForm.value = {
      value: resolveNodePriorityConfigValue(rawPriority) ?? TASK_PRIORITY_INHERIT
    }
    
    if (isUserTask.value) {
      const loop = bo.loopCharacteristics

      // 解析 assigneeConfig（包含执行人类型、接口配置等）
      let assigneeConfig = {}
      if (extProps['assigneeConfig']) {
        try {
          assigneeConfig = JSON.parse(extProps['assigneeConfig'])
        } catch (e) {
          console.error('解析 assigneeConfig 失败:', e)
        }
      }
      
      const completionRate = normalizeMultiInstanceCompletionRate(assigneeConfig.multiInstanceCompletionRate)
      const needAllApprovers = loop?.isSequential || assigneeConfig.multiInstanceNeedAllApprovers == null
        || normalizeMultiInstanceNeedAllApprovers(assigneeConfig.multiInstanceNeedAllApprovers)

      assigneeConfig = normalizeDesignerAssigneeConfig(assigneeConfig)
      const operationPermissions = normalizeNodeOperationPermissions({
        ...assigneeConfig,
        // 早期版本也允许把矩阵直接写成 BPMN 扩展属性；首次保存时同样安全折叠。
        nodeOperationPolicy: assigneeConfig.nodeOperationPolicy
          ?? extProps.nodeOperationPolicy
      })
      const isRelativePositionAssignee =
        ['interface', 'resolver'].includes(assigneeConfig.assigneeType)
        && (assigneeConfig.resolverCode || assigneeConfig.interfaceName)
          === RELATIVE_ORG_POSITION_RESOLVER_CODE
      const isEntityUserReferenceAssignee =
        ['interface', 'resolver'].includes(assigneeConfig.assigneeType)
        && (assigneeConfig.resolverCode || assigneeConfig.interfaceName)
          === ENTITY_USER_REFERENCE_RESOLVER_CODE
      const entityUserReference = normalizeEntityUserReferenceConfig(
        assigneeConfig
      )
      const relativePosition = createRelativePositionForm(assigneeConfig.extraParams)

      const authoringType = isEntityUserReferenceAssignee
        ? ENTITY_USER_REFERENCE_ASSIGNEE_TYPE
        : isRelativePositionAssignee
          ? RELATIVE_ORG_POSITION_ASSIGNEE_TYPE
          : assigneeConfig.assigneeType
      const rawAssignee = bo.get('assignee') || bo.get('flowable:assignee') || ''
      const rawCandidateUsers = bo.get('candidateUsers') || bo.get('flowable:candidateUsers') || ''
      const rawCandidateGroups = bo.get('candidateGroups') || bo.get('flowable:candidateGroups') || ''
      const candidateGroups = rawCandidateGroups || assigneeConfig.candidateGroups
        || (['group', 'role'].includes(authoringType) ? assigneeConfig.assigneeValue : '') || ''
      // 多实例的 BPMN 执行人是引擎变量，人员顺序由配置中的列表决定。
      const candidateUserIds = loop
        ? getUserIdsFromUsernames(assigneeConfig.candidateUsers)
        : normalizeUserKeys([rawAssignee, ...getUserIdsFromUsernames(rawCandidateUsers)])

      assigneeForm.value = { 
        emptyAssigneeStrategy: assigneeConfig.emptyAssigneeStrategy || {
          policy: 'INHERIT',
          fallbackUser: '',
          fallbackGroup: '',
          maxRetries: 3,
          initialDelaySeconds: 60,
          backoffMultiplier: 2,
          responsibilityOwner: ''
        },
        allowTransfer: operationPermissions.allowTransfer,
        allowAddSign: operationPermissions.allowAddSign,
        allowTerminate: operationPermissions.allowTerminate,
        allowWithdraw: operationPermissions.allowWithdraw,
        candidateUsers: rawCandidateUsers,
        candidateGroups,
        candidateUserIds,
        candidateGroupIds: assigneeConfig.groupTags ? candidateGroups.split(',').filter(Boolean) : getGroupIdsFromCodes(candidateGroups),
        groupTags: assigneeConfig.groupTags || {},
        candidateRoleIds: getRoleIdsFromCodes(candidateGroups),
        handlingMode: !loop ? 'CLAIM' : loop.isSequential ? 'SEQUENTIAL' : 'COUNTERSIGN',
        multiInstanceCompletionRate: completionRate,
        multiInstanceNeedAllApprovers: needAllApprovers,
        assigneeType: authoringType || (candidateGroups ? 'group' : 'user'),
        referencedNodeId: assigneeConfig.referencedNodeId || '',
        referencedNodeName: assigneeConfig.referencedNodeName || '',
        resolverCode: assigneeConfig.resolverCode || assigneeConfig.interfaceName || '',
        resolverDisplayName: assigneeConfig.resolverDisplayName || '',
        assignmentMode: assigneeConfig.assignmentMode || '',
        extraParams: assigneeConfig.extraParams || {},
        extraParamsText: JSON.stringify(assigneeConfig.extraParams || {}, null, 2),
        interfaceType: 'resolver',
        interfaceName: assigneeConfig.resolverCode || assigneeConfig.interfaceName || '',
        interfaceMethod: assigneeConfig.interfaceMethod || '',
        interfaceParams: assigneeConfig.interfaceParams || '',
        restMethod: assigneeConfig.restMethod || 'GET',
        resultMapping: assigneeConfig.resultMapping || '',
        entityUserReference,
        relativePosition,
        nextApproverSelection: createNextApproverSelectionConfig(
          assigneeConfig.nextApproverSelection
        )
      }
      
      // 加载审批配置
      let approvalConfig = null
      if (extProps['approvalConfig']) {
        try {
          approvalConfig = JSON.parse(extProps['approvalConfig'])
        } catch (e) {
          console.error('解析 approvalConfig 失败:', e)
        }
      }
      const approvalDefaults = createApprovalConfig()
      approvalForm.value = {
        enabled: approvalConfig?.enabled !== false,
        commentLabel: approvalConfig?.commentLabel || approvalDefaults.commentLabel,
        options: Array.isArray(approvalConfig?.options) && approvalConfig.options.length > 0
          ? approvalConfig.options.map(opt => ({
              remarkRequired: false,
              ...opt,
              requiredFieldCodes: Array.isArray(opt.requiredFieldCodes) ? opt.requiredFieldCodes : []
            }))
          : approvalDefaults.options
      }
      slaForm.value = createSlaForm()
      if (extProps.slaConfig) {
        try {
          const saved = JSON.parse(extProps.slaConfig)
          const snapshot = saved.policySnapshot
          slaForm.value = {
            ...createSlaForm(),
            ...saved,
            // 缺少动作表示旧草稿，需要从原策略复制。显式空列表表示节点只计时。
            escalationSteps: Array.isArray(saved.escalationSteps) ? withoutSlaManager(saved.escalationSteps)
              : snapshot?.policyCode === saved.policyCode && Array.isArray(snapshot?.escalationSteps)
                ? withoutSlaManager(snapshot.escalationSteps)
                : saved.policyCode ? null : []
          }
        } catch (error) {
          console.error('解析 slaConfig 失败:', error)
        }
      }
    }
    if (isCcConfigurable.value) {
      let ccConfig = null
      if (extProps['ccConfig']) {
        try {
          ccConfig = JSON.parse(extProps['ccConfig'])
        } catch (e) {
          console.error('解析 ccConfig 失败:', e)
        }
      }
      const defaultTimings = (isServiceTask.value || isSendTask.value) ? ['EXPLICIT'] : ['TASK_COMPLETE']
      ccForm.value = ccConfig
        ? {
            enabled: ccConfig.enabled === true,
            timings: Array.isArray(ccConfig.timings) && ccConfig.timings.length ? ccConfig.timings : defaultTimings,
            channels: Array.isArray(ccConfig.channels) && ccConfig.channels.length ? ccConfig.channels : ['IN_APP'],
            includeOperator: ccConfig.includeOperator === true,
            allowManualCc: ccConfig.allowManualCc !== false,
            recipientRules: Array.isArray(ccConfig.recipientRules) && ccConfig.recipientRules.length
              ? ccConfig.recipientRules.map(rule => {
                  const extraParams = rule.extraParams || rule.params || {}
                  return {
                    ...createCcRule(),
                    ...rule,
                    values: Array.isArray(rule.values) ? rule.values : [],
                    extraParams,
                    extraParamsText: JSON.stringify(extraParams, null, 2)
                  }
                })
              : [createCcRule()],
            summary: ccConfig.summary || ''
          }
        : {
            enabled: false,
            timings: defaultTimings,
            channels: ['IN_APP'],
            includeOperator: false,
            allowManualCc: true,
            recipientRules: [createCcRule()],
            summary: ''
          }
    }
    if (isServiceTask.value) {
      // 优先根据 BPMN 标准属性判断实现类型（class/expression/delegateExpression）
      const hasStandardImpl = bo.class || bo.expression || bo.delegateExpression
      const restConfigStr = extProps['restConfig']
      if (restConfigStr && !hasStandardImpl) {
        // 只有没有标准实现时才走 REST 配置
        try {
          const restConfig = JSON.parse(restConfigStr)
          serviceForm.value = { implementationType: 'rest', implementation: '', resultVariable: extProps['serviceResultVariable'] || '' }
          restForm.value = { ...restForm.value, ...restConfig }
        } catch (e) {
          console.error('解析 REST 配置失败:', e)
          const implType = 'class'
          serviceForm.value = { implementationType: implType, implementation: SERVICE_EXAMPLES[implType] || '', resultVariable: extProps['serviceResultVariable'] || '' }
        }
      } else {
        const implType = bo.class ? 'class' : bo.expression ? 'expression' : bo.delegateExpression ? 'delegateExpression' : 'class'
        const implValue = bo.class || bo.expression || bo.delegateExpression || SERVICE_EXAMPLES[implType] || ''
        serviceForm.value = { implementationType: implType, implementation: implValue, resultVariable: extProps['serviceResultVariable'] || '' }
      }
    }
    if (isSendTask.value) {
      // 加载发送任务配置
      const sendConfigStr = extProps['sendConfig']
      if (sendConfigStr) {
        try {
          const sendConfig = JSON.parse(sendConfigStr)
          sendForm.value = { ...sendForm.value, ...sendConfig }
        } catch (e) {
          console.error('解析 sendConfig 失败:', e)
        }
      }
    }
    if (isReceiveTask.value) {
      // 加载接收任务配置
      const receiveConfigStr = extProps['receiveConfig']
      if (receiveConfigStr) {
        try {
          const receiveConfig = JSON.parse(receiveConfigStr)
          receiveForm.value = { ...receiveForm.value, ...receiveConfig }
        } catch (e) {
          console.error('解析 receiveConfig 失败:', e)
        }
      }
    }
    if (isManualTask.value) {
      // 加载手动任务配置
      const manualConfigStr = extProps['manualConfig']
      if (manualConfigStr) {
        try {
          const manualConfig = JSON.parse(manualConfigStr)
          manualForm.value = { ...manualForm.value, ...manualConfig }
        } catch (e) {
          console.error('解析 manualConfig 失败:', e)
        }
      }
    }
    if (isBusinessRuleTask.value) {
      // 加载业务规则任务配置
      const ruleConfigStr = extProps['ruleConfig']
      if (ruleConfigStr) {
        try {
          const ruleConfig = JSON.parse(ruleConfigStr)
          ruleForm.value = { ...ruleForm.value, ...ruleConfig }
        } catch (e) {
          console.error('解析 ruleConfig 失败:', e)
        }
      }
    }
    if (isCallActivity.value || isSubProcess.value) {
      subProcessSource.value = 'embedded'
      callForm.value = readCalledProcessConfig(bo)
      try {
        callForm.value = readCalledProcessConfig(bo, extProps['callConfig'])
      } catch (e) {
        console.error('解析 callConfig 失败:', e)
      }
    }
    if (isSequenceFlow.value) {
      // 解析条件表达式
      let expressionBody = bo.conditionExpression?.body || ''
      conditionForm.value = { 
        type: extProps.sequenceFlowCondition ? 'interface' : bo.conditionExpression ? 'expression' : bo.sourceRef?.default === bo ? 'default' : '',
        expression: expressionBody 
      }
      conditionInterfaceForm.value = { providerCode: '', extraParamsText: '{}' }
      if (extProps.sequenceFlowCondition) {
        try {
          const config = JSON.parse(extProps.sequenceFlowCondition)
          conditionInterfaceForm.value = {
            providerCode: config.providerCode || '',
            extraParamsText: JSON.stringify(config.extraParams ?? {}, null, 2)
          }
        } catch {
          // 保留损坏内容供用户修正，不能静默丢掉条件后保存成无条件流。
          conditionInterfaceForm.value.extraParamsText = extProps.sequenceFlowCondition
        }
      }
      hasCondition.value = !!bo.conditionExpression
      
      const savedConditionRoot = parseFlowConditionConfig(extProps['conditionGroupConfig'])
      const parsedConditionRoot = savedConditionRoot || parseFlowConditionExpression(expressionBody)
      conditionRoot.value = parsedConditionRoot || createFlowConditionGroup()
      // 网关类型转换可能只留下可视化元数据而移除执行表达式；必须显式提示用户重新应用。
      staleConditionConfig.value = Boolean(
        String(extProps['conditionGroupConfig'] || '').trim()
        && !bo.conditionExpression
        && bo.sourceRef?.default !== bo
        && ['bpmn:ExclusiveGateway', 'bpmn:InclusiveGateway'].includes(bo.sourceRef?.$type)
      )
      conditionParseWarning.value = expressionBody && !parsedConditionRoot
        ? '原表达式会继续保留且不会被自动覆盖。若要使用条件组，请先确认并清空原表达式。'
        : ''
      
      // 加载连线状态配置
      loadStatusConfig(bo)
      
      // 加载源节点的审批选项（用于条件配置 approved 下拉）
      loadSourceNodeApprovalOptions(bo)
      
      // 加载实体字段（用于条件表达式编辑器）
      if (boundEntity.value?.id) {
        loadEntityFields()
      }
    }
    if (isTask.value || isGateway.value) {
      if (isUserTask.value) loadAutoSkipConfig(bo, extProps)
      else resetAutoSkipState()
    }
    if (initializationIsUserTask) {
      nodeFormInitializing.value = true
      try {
        await loadEntityForms()
        // 流程、节点或请求代次任一变化，都说明本次异步结果已过期。
        const initializationStillCurrent = isNodeFormInitializationCurrent({
          sequence: initializationSequence,
          activeSequence: nodeFormInitializationSequence,
          elementId: initializationElementId,
          currentElementId: props.element?.id || props.element?.businessObject?.id,
          processId: initializationProcessId,
          currentProcessId: String(props.processId || '').trim()
        })
        if (initializationStillCurrent) {
          const rawLegacyFormKey = String(
            bo.get?.('formKey') || bo.get?.('flowable:formKey') || bo.formKey || ''
          ).trim()
          const resolvedForm = resolveNodeFormSelection({
            entityFormIds: extProps['entityFormIds'],
            entityFormId: extProps['entityFormId'],
            legacyFormKey: rawLegacyFormKey,
            entityForms: entityFormOptions.value,
            entityFormBindingMode: extProps['entityFormBindingMode'],
            entityFormReadonly: extProps['entityFormReadonly'] === 'true',
            entityCode: extProps['entityCode'] || '',
            boundEntityCode: boundEntity.value?.entityCode || ''
          })
          formConfig.value = {
            entityFormId: resolvedForm.selectionValue,
            entityFormIds: resolvedForm.entityFormIds,
            isReadonly: resolvedForm.isReadonly,
            entityCode: resolvedForm.entityCode
          }
          legacyFormKey.value = resolvedForm.legacyFormKey
          unresolvedNodeFormBinding.value = resolvedForm.unresolvedBinding
          nodeFormSelectionDirty.value = false
        }
      } finally {
        if (initializationSequence === nodeFormInitializationSequence) {
          nodeFormInitializing.value = false
        }
      }
    }
  }
}, { immediate: true })

// ========== 更新方法 ==========
function getModeling() { return props.element?._modeler?.get('modeling') }
function getModdle() { return props.element?._modeler?.get('moddle') }
function getProcessBpmnElements() {
  try {
    return props.element?._modeler?.get('elementRegistry')?.getAll?.() || []
  } catch {
    return []
  }
}
function getCurrentUserTaskReferenceOptions() {
  const elements = getProcessBpmnElements().filter(element => {
    if (element?.type !== 'bpmn:UserTask') return true
    const serialized = getExtensionProperties(toRaw(element.businessObject || element)).assigneeConfig
    if (!serialized) return true
    try {
      const config = typeof serialized === 'string' ? JSON.parse(serialized) : serialized
      // 全员共享范围由节点直接使用，不能展开为可被其他节点复用的名单。
      return config?.assigneeType !== ALL_ENABLED_USERS_ASSIGNEE_TYPE
    } catch {
      return true
    }
  })
  return buildUserTaskReferenceOptions(
    elements,
    basicForm.value.id || props.element?.id
  )
}

/** 与发布校验一致，只展示同一作用域内每轮都必须经过的单人任务。 */
function isRequiredRelativePositionPredecessor(current, source) {
  if (!current || !source || source === current || source.$parent !== current.$parent
      || source.loopCharacteristics?.$type === 'bpmn:MultiInstanceLoopCharacteristics'
      || source.skipExpression || String(getExtensionProperties(source).skipNode).toLowerCase() === 'true') return false
  for (let scope = current.$parent; scope?.$type === 'bpmn:SubProcess'; scope = scope.$parent) {
    if (scope.loopCharacteristics?.$type === 'bpmn:MultiInstanceLoopCharacteristics') return false
  }
  const pending = [current]
  const visited = new Set()
  let reachedSource = false
  while (pending.length) {
    const node = pending.pop()
    if (visited.has(node.id)) continue
    visited.add(node.id)
    if (node.$type === 'bpmn:BoundaryEvent' || !node.incoming?.length) return false
    for (const { sourceRef } of node.incoming) {
      if (sourceRef === source) {
        reachedSource = true
      } else if (!sourceRef || sourceRef === current || sourceRef.$parent !== current.$parent) {
        return false
      } else {
        pending.push(sourceRef)
      }
    }
  }
  return reachedSource
}

// 获取扩展属性
function getExtensionProperties(bo) {
  const props = {}
  if (!bo.extensionElements) return props
  const extElements = bo.extensionElements.get('values') || []
  
  // 支持 flowable:Properties，兼容旧数据 camunda:Properties
  let propElement = extElements.find(v => v.$type === 'flowable:Properties')
  if (!propElement) {
    propElement = extElements.find(v => v.$type === 'camunda:Properties')
  }
  
  if (propElement) {
    // properties 可能在 values 或 properties 属性中
    const values = propElement.get('values') || propElement.get('properties') || propElement.values || propElement.properties || []
    values.forEach(p => {
      if (p && p.name) {
        props[p.name] = p.value
      }
    })
  }
  return props
}

function updateProperty(prop, value) {
  const modeling = getModeling()
  if (!modeling) return
  const updates = {}
  if (value === null || value === undefined) {
    updates[prop] = null
  } else {
    updates[prop] = value
  }
  modeling.updateProperties(toRaw(props.element), updates)
}

function updateDocumentation() {
  const modeling = getModeling(), moddle = getModdle()
  if (!modeling || !moddle) return
  const docs = basicForm.value.documentation ? [moddle.create('bpmn:Documentation', { text: basicForm.value.documentation })] : []
  modeling.updateProperties(toRaw(props.element), { documentation: docs })
}

watch(
  [assigneeForm, () => assigneeForm.value.handlingMode],
  ([form, mode], [previousForm, previousMode]) => {
    // 切换节点会回填整份表单，只有编辑当前表单的办理方式时才调整其来源。
    if (form === previousForm && mode !== previousMode) {
      onHandlingModeChange(mode, previousMode)
    }
  }
)

/** 切换方式时仅重选不适用的来源或用途发生变化的接口。 */
function onHandlingModeChange(mode, previousMode) {
  const form = assigneeForm.value
  if (mode === 'SEQUENTIAL') {
    form.nextApproverSelection = createNextApproverSelectionConfig({
      ...form.nextApproverSelection,
      editable: false,
      source: { type: 'NODE_ASSIGNMENT' }
    })
  }
  if ((mode === 'SEQUENTIAL' && !SEQUENTIAL_ASSIGNEE_TYPES.includes(form.assigneeType))
      || (mode !== 'CLAIM' && form.assigneeType === ALL_ENABLED_USERS_ASSIGNEE_TYPE)) {
    form.assigneeType = 'user'
    onAssigneeTypeChange('user')
  } else if (form.assigneeType === 'interface'
      && (mode === 'CLAIM' || previousMode === 'CLAIM')) {
    // 顺序和会签均使用 MULTI_INSTANCE，跨抢占切换时才需重选接口。
    form.resolverCode = ''
    form.resolverDisplayName = ''
    form.interfaceName = ''
  }
}

/** 把办理方式映射为 Flowable 循环，并固定顺序方式的通过与结束规则。 */
function updateMultiInstance() {
  const modeling = getModeling(), moddle = getModdle()
  if (!modeling || !moddle) return
  const nodeId = basicForm.value.id || props.element?.businessObject?.id
  const form = assigneeForm.value
  const collection = buildNodeScopedMultiInstanceCollection(nodeId)
  const { completionRate, needAllApprovers } = multiInstanceRules()
  const elementVariable = 'assignee'
  const completionCondition = buildMultiInstanceCompletionCondition({
    decision: MULTI_INSTANCE_DECISION_COUNTERSIGN,
    completionRate,
    needAllApprovers,
    nodeId
  })
  const loop = moddle.create('bpmn:MultiInstanceLoopCharacteristics', {
    isSequential: form.handlingMode === 'SEQUENTIAL',
    collection,
    elementVariable
  })
  loop.completionCondition = moddle.create('bpmn:FormalExpression', { body: completionCondition })

  // 每个实例仅分配给当前人员，清除先前抢占任务的候选身份。
  modeling.updateProperties(toRaw(props.element), {
    loopCharacteristics: loop,
    assignee: '${assignee}',
    candidateGroups: undefined,
    candidateUsers: undefined
  })
  updateExtensionProperty('multiInstanceConfig', JSON.stringify({
    collection,
    elementVariable,
    completionCondition,
    multiInstanceApprovedCountVariable: buildNodeScopedMultiInstanceApprovedCountVariable(nodeId)
  }))
}

function multiInstanceRules() {
  const form = assigneeForm.value
  return form.handlingMode === 'SEQUENTIAL'
    ? { completionRate: 100, needAllApprovers: false }
    : {
        completionRate: normalizeMultiInstanceCompletionRate(form.multiInstanceCompletionRate),
        needAllApprovers: form.multiInstanceNeedAllApprovers === true
      }
}

function onServiceTypeChange() {
  const type = serviceForm.value.implementationType
  if (type === 'rest') {
    if (!restForm.value.url) restForm.value.url = SERVICE_EXAMPLES.rest
  } else {
    if (!serviceForm.value.implementation) {
      serviceForm.value.implementation = SERVICE_EXAMPLES[type] || ''
    }
  }
}

function updateServiceImplementation() {
  const modeling = getModeling()
  if (!modeling) return
  const updates = { class: undefined, expression: undefined, delegateExpression: undefined }
  if (serviceForm.value.implementation) updates[serviceForm.value.implementationType] = serviceForm.value.implementation
  modeling.updateProperties(toRaw(props.element), updates)
  // 清除可能残留的 REST 配置扩展属性，避免回显时误判为 REST 类型
  updateExtensionProperty('restConfig', null)
}

function getFullExpression() {
  if (conditionForm.value.type === 'interface') return buildSequenceFlowConditionExpression(toRaw(props.element).businessObject.id)
  if (conditionParseWarning.value) return conditionForm.value.expression || ''
  return buildFlowConditionExpression(conditionRoot.value, getFieldType)
}

// 获取源网关/节点对象(element)
function getSourceElement() {
  const el = toRaw(props.element)
  if (!el) return null
  // 对于 sequenceFlow，source 属性指向源节点 element
  // 使用 toRaw 确保返回原始对象，避免 Vue Proxy 问题
  return toRaw(el.source)
}

function onConditionTypeChange(type) {
  if (type === 'expression') {
    conditionParseWarning.value = ''
    if (!conditionRoot.value?.children?.length) {
      conditionRoot.value = createFlowConditionGroup()
    }
    updateCondition()
  } else if (type === 'default') {
    conditionParseWarning.value = ''
  } else {
    conditionForm.value.expression = ''
    conditionRoot.value = createFlowConditionGroup()
    conditionParseWarning.value = ''
  }
}

function updateCondition() {
  if (conditionForm.value.type !== 'expression' || conditionParseWarning.value) return
  const expression = buildFlowConditionExpression(conditionRoot.value, getFieldType)
  conditionForm.value.expression = expression
}

function resetConditionGroups() {
  conditionRoot.value = createFlowConditionGroup()
  conditionParseWarning.value = ''
  conditionForm.value.expression = ''
  updateCondition()
}

/** 加载绑定实体字段及选择类数据字典，等待选项后再校验流程归属，避免串入其他实体的候选。 */
async function loadEntityFields() {
  const requestedEntityId = String(boundEntity.value?.id || '').trim()
  const requestedProcessId = String(props.processId || '').trim()
  if (!requestedEntityId) {
    entityFields.value = []
    return
  }
  try {
    const res = await request.get(
      `/entity-form/entity/${requestedEntityId}/fields`
    )
    const fields = Array.isArray(res) ? await loadProcessConditionFieldOptions(res, getItemTreeByDictCode) : []
    // 快速切换流程或实体时，过期响应不得覆盖当前实体的候选字段。
    if (String(boundEntity.value?.id || '').trim() !== requestedEntityId
        || String(props.processId || '').trim() !== requestedProcessId) {
      return
    }
    entityFields.value = fields
  } catch (e) {
    if (String(boundEntity.value?.id || '').trim() !== requestedEntityId
        || String(props.processId || '').trim() !== requestedProcessId) {
      return
    }
    console.error('加载实体字段失败:', e)
    entityFields.value = []
  }
}

// 获取字段类型
function getFieldType(fieldName) {
  if (fieldName === 'approved') return 'select'
  const field = entityFields.value.find(f =>
    getProcessConditionFieldCode(f) === fieldName
    || f.fieldName === fieldName)
  return getProcessConditionFieldType(field)
}

/** 恢复自动跳过四态，并将可安全解析的历史表达式转换为条件组。 */
function loadAutoSkipConfig(bo, extProps) {
  advancedForm.value = createAutoSkipForm(
    extProps.skipNode,
    bo.skipExpression,
    extProps.autoSkipDecision
  )
  skipDecisionForm.value = parseAutoSkipDecisionConfig(extProps.autoSkipDecision)
  skipConditionOriginalExpression.value = advancedForm.value.skipExpression
  skipConditionDirty.value = false
  skipConditionParseWarning.value = ''

  if (advancedForm.value.skipMode !== AUTO_SKIP_MODE.CONDITIONAL) {
    skipConditionRoot.value = createFlowConditionGroup()
    return
  }

  const expressionRoot = parseFlowConditionExpression(advancedForm.value.skipExpression)
  // skipExpression 是运行时单一权威；条件元数据只在表达式缺失时兜底，
  // 不能用可能陈旧的分组配置覆盖 XML 中实际会执行的表达式。
  const savedRoot = parseFlowConditionConfig(extProps.skipConditionGroupConfig)
  const parsedRoot = resolveAutoSkipConditionRoot(
    advancedForm.value.skipExpression,
    expressionRoot,
    savedRoot
  )
  // 实体字段仍可能在异步加载；此处保留 XML 原表达式，避免数值/布尔值
  // 因暂时缺少字段类型而被条件构建器错误改写成字符串。
  const validation = validateAutoSkipExpression(advancedForm.value.skipExpression)
  if (parsedRoot && validation.valid) {
    skipConditionRoot.value = parsedRoot
    return
  }

  skipConditionRoot.value = createFlowConditionGroup()
  skipConditionParseWarning.value = validation.valid
    ? '原表达式会继续保留且不会被自动覆盖。若要使用条件组，请先确认并清空原表达式。'
    : `${validation.message}。原表达式会继续保留；请清空后改用条件组。`
}

function resetAutoSkipState() {
  advancedForm.value = createAutoSkipForm()
  skipConditionRoot.value = createFlowConditionGroup()
  skipConditionParseWarning.value = ''
  skipConditionOriginalExpression.value = ''
  skipConditionDirty.value = false
  skipDecisionForm.value = { providerCode: '', extraParamsText: '{}' }
}

/**
 * 四种跳过方式互斥；跨模式切换时同步清空隐藏条件与接口配置，
 * 避免 OFF/ALWAYS 状态中的历史残留在返回 CONDITIONAL/INTERFACE 时被复活。
 */
function onAutoSkipModeChange(nextMode) {
  const previousMode = advancedForm.value.skipMode
  advancedForm.value = transitionAutoSkipMode(advancedForm.value, nextMode)
  if (previousMode === advancedForm.value.skipMode) return

  skipConditionRoot.value = createFlowConditionGroup()
  skipConditionParseWarning.value = ''
  skipConditionOriginalExpression.value = ''
  skipConditionDirty.value = false
  skipDecisionForm.value = { providerCode: '', extraParamsText: '{}' }
}

function getSkipExpressionPreview() {
  if (skipConditionParseWarning.value) {
    return advancedForm.value.skipExpression
  }
  if (!skipConditionDirty.value && skipConditionOriginalExpression.value) {
    return skipConditionOriginalExpression.value
  }
  return buildAutoSkipExpression(skipConditionRoot.value, getFieldType)
}

function updateSkipCondition() {
  skipConditionDirty.value = true
  skipConditionParseWarning.value = ''
  advancedForm.value.skipExpression = buildAutoSkipExpression(
    skipConditionRoot.value,
    getFieldType
  )
}

function resetSkipConditionGroups() {
  skipConditionRoot.value = createFlowConditionGroup()
  skipConditionParseWarning.value = ''
  skipConditionOriginalExpression.value = ''
  skipConditionDirty.value = true
  advancedForm.value.skipExpression = ''
}

/** 在各分组写入画布前校验跳过条件，避免未填完的条件导致节点配置只应用一部分。 */
function validateAndSerializeAutoSkipConfig() {
  let expression = advancedForm.value.skipExpression
  let autoSkipDecision = null
  if (advancedForm.value.skipMode === AUTO_SKIP_MODE.CONDITIONAL) {
    expression = getSkipExpressionPreview()
    if (!expression) {
      ElMessage.warning('请补齐自动跳过条件')
      return null
    }
    const validation = validateAutoSkipExpression(expression)
    if (!validation.valid) {
      ElMessage.warning(validation.message)
      return null
    }
  }
  if (advancedForm.value.skipMode === AUTO_SKIP_MODE.INTERFACE) {
    try {
      const decision = buildAutoSkipDecisionConfig(skipDecisionForm.value)
      expression = buildAutoSkipDecisionExpression(
        props.element?.id || basicForm.value.id
      )
      autoSkipDecision = JSON.stringify(decision)
    } catch (error) {
      ElMessage.warning(error.message)
      return null
    }
  }

  return {
    ...serializeAutoSkipForm({
      ...advancedForm.value,
      skipExpression: expression
    }),
    autoSkipDecision
  }
}

function updateAutoSkipConfig(config) {
  const modeling = getModeling()
  if (!modeling) {
    ElMessage.warning('模型未初始化')
    return false
  }

  // skipExpression 在 flowable moddle 描述中是 String 属性，不能写 FormalExpression 对象。
  advancedForm.value.skipExpression = config.skipExpression || ''
  modeling.updateProperties(toRaw(props.element), {
    skipExpression: config.skipExpression
  })
  updateExtensionProperty('skipNode', config.skipNode)
  updateExtensionProperty('autoSkipDecision', config.autoSkipDecision || null)
  if (advancedForm.value.skipMode === AUTO_SKIP_MODE.CONDITIONAL
      && !skipConditionParseWarning.value) {
    updateExtensionProperty(
      'skipConditionGroupConfig',
      serializeFlowConditionConfig(skipConditionRoot.value)
    )
    skipConditionOriginalExpression.value = config.skipExpression
    skipConditionDirty.value = false
  } else if (advancedForm.value.skipMode !== AUTO_SKIP_MODE.CONDITIONAL) {
    updateExtensionProperty('skipConditionGroupConfig', null)
    skipConditionOriginalExpression.value = ''
    skipConditionDirty.value = false
  }
  return true
}

async function loadSlaOptions() {
  try {
    const [policies, calendars] = await Promise.all([
      request.get('/task-sla-policies/published'),
      request.get('/work-calendars')
    ])
    slaPolicyOptions.value = Array.isArray(policies) ? policies : []
    workCalendarOptions.value = (Array.isArray(calendars) ? calendars : [])
      .filter(item => item.status === 'PUBLISHED')
  } catch (error) {
    console.warn('加载SLA策略或工作日历失败:', error)
  }
}

function updateSlaConfig() {
  const { policySnapshot, calendarSnapshot, calendarResolutionSnapshot, snapshotVersion, ...config } = slaForm.value
  // 发布快照由后端生成。旧策略动作加载失败时保留缺省字段，由发布器完成转换。
  if (config.escalationSteps == null) delete config.escalationSteps
  if (!config.enabled) {
    updateExtensionProperty('slaConfig', JSON.stringify(config))
    return true
  }
  if (!slaForm.value.policyCode) {
    ElMessage.warning('请选择已发布的SLA策略')
    return false
  }
  if (slaForm.value.calendarSource === 'NODE' && !slaForm.value.calendarCode) {
    ElMessage.warning('请选择节点工作日历')
    return false
  }
  if (slaForm.value.calendarSource === 'PROCESS' && !slaForm.value.processCalendarCode) {
    ElMessage.warning('请选择流程工作日历')
    return false
  }
  if (slaForm.value.calendarSource === 'BUSINESS_DEPT' && !slaForm.value.businessFieldCode) {
    ElMessage.warning('请选择业务归属部门字段')
    return false
  }
  updateExtensionProperty('slaConfig', JSON.stringify(config))
  return true
}

// ========== 执行人配置更新方法 ==========
function onAssigneeTypeChange(type) {
  // 切换类型时清空之前的配置
  assigneeForm.value.candidateUsers = ''
  assigneeForm.value.candidateGroups = ''
  assigneeForm.value.candidateUserIds = []
  assigneeForm.value.candidateGroupIds = []
  assigneeForm.value.groupTags = {}
  assigneeForm.value.candidateRoleIds = []
  assigneeForm.value.referencedNodeId = ''
  assigneeForm.value.referencedNodeName = ''
  if (type === ALL_ENABLED_USERS_ASSIGNEE_TYPE) {
    // 全员共享待办时不由前序办理人覆盖其候选范围。
    assigneeForm.value.nextApproverSelection = createNextApproverSelectionConfig()
  }
  clearRelativePositionPreview()
  if (type === ENTITY_USER_REFERENCE_ASSIGNEE_TYPE) {
    assigneeForm.value.entityUserReference = normalizeEntityUserReferenceConfig({
      entityCode: boundEntity.value?.entityCode || ''
    })
    assigneeForm.value.resolverCode = ENTITY_USER_REFERENCE_RESOLVER_CODE
    assigneeForm.value.resolverDisplayName = ENTITY_USER_REFERENCE_RESOLVER_DISPLAY_NAME
    assigneeForm.value.assignmentMode = isMultiInstance.value
      ? 'CANDIDATE' : 'DIRECT'
    assigneeForm.value.extraParams = {}
    assigneeForm.value.extraParamsText = '{}'
  } else if (type === RELATIVE_ORG_POSITION_ASSIGNEE_TYPE) {
    assigneeForm.value.relativePosition = createRelativePositionForm()
    assigneeForm.value.resolverCode = RELATIVE_ORG_POSITION_RESOLVER_CODE
    assigneeForm.value.resolverDisplayName = '相对组织职务'
    assigneeForm.value.assignmentMode = assigneeForm.value.relativePosition.assignmentMode
    assigneeForm.value.extraParams = {}
    assigneeForm.value.extraParamsText = '{}'
  } else if (type !== 'interface'
      || [
        RELATIVE_ORG_POSITION_RESOLVER_CODE,
        ENTITY_USER_REFERENCE_RESOLVER_CODE
      ].includes(assigneeForm.value.resolverCode)) {
    assigneeForm.value.resolverCode = ''
    assigneeForm.value.resolverDisplayName = ''
    assigneeForm.value.assignmentMode = ''
    assigneeForm.value.extraParams = {}
    assigneeForm.value.extraParamsText = '{}'
  }
}

/** 读取画布中各 UserTask 已保存的节点引用关系，供设计期基础环检测。 */
function getNodeAssignmentReferences() {
  const references = new Map()
  for (const element of getProcessBpmnElements()) {
    if (element?.type !== 'bpmn:UserTask') continue
    const businessObject = toRaw(element.businessObject || element)
    const serialized = getExtensionProperties(businessObject).assigneeConfig
    if (!serialized) continue
    try {
      const config = normalizeNodeReferenceAssigneeConfig(
        typeof serialized === 'string' ? JSON.parse(serialized) : serialized
      )
      if (config.assigneeType === NODE_REFERENCE_ASSIGNEE_TYPE
          && config.referencedNodeId) {
        references.set(String(element.id || businessObject.id), config.referencedNodeId)
      }
    } catch {
      // 其他节点的损坏配置由发布校验统一报告，这里只跳过无法解析的环检测边。
    }
  }
  return references
}

/** 校验并解析当前选择；后端发布及运行时仍会再次做权威校验。 */
function validateReferencedNodeAssignment() {
  const currentNodeId = String(
    basicForm.value.id || props.element?.businessObject?.id || props.element?.id || ''
  ).trim()
  const referencedNodeId = String(
    assigneeForm.value.referencedNodeId || ''
  ).trim()
  if (!referencedNodeId) {
    return { valid: false, message: '请选择要引用的用户任务节点' }
  }
  if (referencedNodeId === currentNodeId) {
    return { valid: false, message: '不能引用当前节点自身的审批人' }
  }
  // 保存校验直接读取 registry，避免 computed 尚未来得及响应画布命令。
  const option = getCurrentUserTaskReferenceOptions().find(
    item => item.nodeId === referencedNodeId
  )
  if (!option) {
    return { valid: false, message: '引用节点不存在或不属于当前流程的其他用户任务' }
  }
  const referenceChainValidation = validateNodeReferenceChain(
    currentNodeId,
    referencedNodeId,
    getNodeAssignmentReferences(),
    MAX_NODE_REFERENCE_DEPTH,
    new Set([
      currentNodeId,
      ...getCurrentUserTaskReferenceOptions().map(item => item.nodeId)
    ])
  )
  if (!referenceChainValidation.valid) {
    return {
      valid: false,
      message: referenceChainValidation.reason === 'depth'
        ? `节点审批人引用最多支持 ${MAX_NODE_REFERENCE_DEPTH} 层`
        : referenceChainValidation.reason === 'invalid_target'
          ? '节点审批人引用链包含不存在或不属于当前流程的用户任务'
          : '节点审批人引用不能形成循环'
    }
  }
  return { valid: true, option }
}

function onReferencedNodeChange() {
  if (!assigneeForm.value.referencedNodeId) {
    assigneeForm.value.referencedNodeName = ''
    return
  }
  const validation = validateReferencedNodeAssignment()
  if (!validation.valid) {
    assigneeForm.value.referencedNodeId = ''
    assigneeForm.value.referencedNodeName = ''
    ElMessage.warning(validation.message)
    return
  }
  assigneeForm.value.referencedNodeName = validation.option.nodeName
    || validation.option.label
}

// ========== 表单配置更新方法 ==========
function onEntityFormChange(selectionValue) {
  nodeFormSelectionDirty.value = true
  unresolvedNodeFormBinding.value = null
  legacyFormKey.value = ''
  formConfig.value.entityFormId = selectionValue || DEFAULT_NODE_FORM_VALUE

  if (formConfig.value.entityFormId === DEFAULT_NODE_FORM_VALUE) {
    formConfig.value.entityFormIds = []
    formConfig.value.entityCode = defaultEntityForm.value?.entityCode
      || boundEntity.value?.entityCode
      || ''
    return
  }

  const selectedForm = entityFormOptions.value.find(form =>
    String(form?.id || '') === String(formConfig.value.entityFormId || ''))
  formConfig.value.entityFormIds = selectedForm ? [String(selectedForm.id)] : []
  formConfig.value.entityCode = selectedForm?.entityCode || boundEntity.value?.entityCode || ''
}

function updateNodeFormBind() {
  if (!props.element) return false
  if (nodeFormInitializing.value || entityFormsLoading.value) {
    ElMessage.warning('节点表单仍在加载，请稍后再应用')
    return false
  }
  const rawElement = toRaw(props.element)
  const modeling = getModeling()
  if (!modeling) {
    ElMessage.warning('模型未初始化')
    return false
  }

  const plan = buildNodeFormPersistencePlan({
    selectionValue: formConfig.value.entityFormId,
    entityForms: entityFormOptions.value,
    unresolvedBinding: unresolvedNodeFormBinding.value,
    selectionDirty: nodeFormSelectionDirty.value,
    boundEntityCode: boundEntity.value?.entityCode || ''
  })
  if (plan.mode === 'PRESERVE') {
    ElMessage.warning('无法识别的历史节点表单绑定已原样保留')
    return true
  }
  if (plan.mode === 'MISSING_DEFAULT') {
    ElMessage.warning('当前实体尚未设置默认表单，请先设置默认表单或为节点指定具体表单')
    return false
  }
  if (plan.mode === 'INVALID') {
    ElMessage.warning('所选实体表单已失效，请重新选择')
    return false
  }

  // 新配置统一写实体表单扩展属性；旧 formKey 只读兼容，用户确认选择后即清理。
  modeling.updateProperties(rawElement, {
    formKey: null,
    'flowable:formKey': null,
    'flowable:formData': null
  })
  updateExtensionProperty('entityFormId', plan.entityFormId)
  updateExtensionProperty('entityFormIds', null)
  updateExtensionProperty('entityFormBindingMode', plan.mode)
  updateExtensionProperty('entityFormReadonly', formConfig.value.isReadonly ? 'true' : 'false')
  updateExtensionProperty('entityCode', plan.entityCode)

  formConfig.value.entityFormId = plan.mode === 'DEFAULT'
    ? DEFAULT_NODE_FORM_VALUE
    : plan.entityFormId
  formConfig.value.entityFormIds = plan.mode === 'SPECIFIC' ? [plan.entityFormId] : []
  formConfig.value.entityCode = plan.entityCode
  legacyFormKey.value = ''
  unresolvedNodeFormBinding.value = null
  nodeFormSelectionDirty.value = false
  return true
}

/** 领域编辑器只提交配置；所有 BPMN 扩展写入集中走可撤销的适配器。 */
function updateExtensionProperty(name, value, replaceCompatible = false) {
  try {
    const saved = updateBpmnExtensionProperty(toRaw(props.element), getModdle(), getModeling(), name, value, replaceCompatible)
    if (!saved) console.warn('无法保存扩展属性：节点或模型未初始化', name)
  } catch (error) {
    console.error('updateExtensionProperty 失败:', error)
    ElMessage.error('保存失败: ' + (error.message || '未知错误'))
    throw error
  }
}

function onAssigneeResolverSelected(option) {
  assigneeForm.value.resolverDisplayName = option?.displayName || ''
  assigneeForm.value.interfaceName = option?.key || ''
}

function parseJsonObject(value, label) {
  let parsed
  try {
    parsed = value?.trim() ? JSON.parse(value) : {}
  } catch {
    throw new Error(`${label} 不是合法 JSON`)
  }
  if (!parsed || Array.isArray(parsed) || typeof parsed !== 'object') {
    throw new Error(`${label} 必须是 JSON 对象`)
  }
  return parsed
}

function updateCandidateGroups() {
  assigneeForm.value.groupTags = Object.fromEntries(Object.entries(assigneeForm.value.groupTags || {})
    .filter(([code]) => assigneeForm.value.candidateGroupIds.includes(code)))
  assigneeForm.value.candidateGroups = assigneeForm.value.candidateGroupIds.join(',')
}

/**
 * 内置语义类型仅存在于设计器展示层；BPMN 统一写回 v2 interface 契约，
 * 让发布校验、普通任务和多实例都经过同一人员解析器边界。
 */
function projectedAssigneeFormForPersistence() {
  const { completionRate, needAllApprovers } = multiInstanceRules()
  const form = {
    ...assigneeForm.value,
    isMultiInstance: isMultiInstance.value,
    multiInstanceDecision: MULTI_INSTANCE_DECISION_COUNTERSIGN,
    multiInstanceCompletionRate: completionRate,
    multiInstanceNeedAllApprovers: needAllApprovers
  }
  if (form.assigneeType === 'group') return projectGroupTagAssignment(form)

  let resolverConfig
  if (form.assigneeType === ENTITY_USER_REFERENCE_ASSIGNEE_TYPE) {
    resolverConfig = buildEntityUserReferenceResolverConfig({
      ...form.entityUserReference,
      entityCode: boundEntity.value?.entityCode || '',
      fieldType: selectedEntityUserReferenceField.value?.fieldType,
      multiple: entityUserReferenceMultiple.value,
      isMultiInstance: form.isMultiInstance
    })
  } else if (form.assigneeType === RELATIVE_ORG_POSITION_ASSIGNEE_TYPE) {
    resolverConfig = buildRelativeOrgPositionResolverConfig(form.relativePosition)
  } else {
    return form
  }
  return { ...form, ...resolverConfig, extraParamsText: JSON.stringify(resolverConfig.extraParams, null, 2) }
}

function updateAssigneeInterface() {
  const projected = projectedAssigneeFormForPersistence()
  const extraParams = projected.assigneeType === 'interface'
    && [
      RELATIVE_ORG_POSITION_RESOLVER_CODE,
      ENTITY_USER_REFERENCE_RESOLVER_CODE,
      GROUP_TAG_RESOLVER_CODE
    ].includes(projected.resolverCode)
    ? projected.extraParams
    : parseJsonObject(projected.extraParamsText, '办理人接口 extraParams')
  assigneeForm.value.extraParams = extraParams
  assigneeForm.value.interfaceName = projected.resolverCode
  const interfaceConfig = {
    type: 'resolver',
    usage: isMultiInstance.value
      ? 'MULTI_INSTANCE'
      : 'ASSIGNEE',
    resolverCode: projected.resolverCode,
    extraParams
  }
  updateExtensionProperty('assigneeInterface', JSON.stringify(interfaceConfig))
}

function updateAssigneeConfig() {
  const config = buildAssigneeConfig(projectedAssigneeFormForPersistence())
  // 使用 updateExtensionProperty 存储 JSON 字符串
  updateExtensionProperty('assigneeConfig', JSON.stringify(config))
  // 兼容清理早期版本写在 assigneeConfig 外层的独立矩阵属性。
  updateExtensionProperty('nodeOperationPolicy', null)
}

// REST接口配置更新
function updateRestConfig() {
  const modeling = getModeling()
  if (!modeling) return
  // 将REST配置存储到扩展属性中（使用 flowable:Properties）
  const restConfig = { ...restForm.value }
  updateExtensionProperty('restConfig', JSON.stringify(restConfig))
  // 清除其他实现方式
  modeling.updateProperties(toRaw(props.element), { 
    class: undefined,
    expression: undefined,
    delegateExpression: undefined
  })
}

function getRestBodyPlaceholder() {
  return '{\n  "entityDataId": "${entityDataId}",\n  "status": "approved"\n}'
}

function getConfigurationSections() {
  const sections = ['basic']
  if (isUserTask.value) sections.push('assignee', 'form', 'approval')
  if (isServiceTask.value) sections.push('service')
  if (isSendTask.value) sections.push('send')
  if (isReceiveTask.value) sections.push('receive')
  if (isManualTask.value) sections.push('manual')
  if (isBusinessRuleTask.value) sections.push('rule')
  if (isCallActivity.value) sections.push('call')
  if (isSequenceFlow.value) sections.push('condition')
  if (isCcConfigurable.value) sections.push('cc')
  if (isUserTask.value) sections.push('advanced')
  return sections
}

function applyConfigurationSection(section, autoSkipConfig) {
  try {
    // 检查 element 是否有效
    if (!props.element || !props.element.businessObject) {
      ElMessage.warning('请先选择流程节点')
      return false
    }
    
    switch (section) {
      case 'basic':
        updateProperty('name', basicForm.value.name)
        updateDocumentation()
        if (supportsNodeCode.value) {
          const savedCode = getExtensionProperties(toRaw(props.element).businessObject).nodeCode || ''
          if (basicForm.value.code !== savedCode) updateExtensionProperty('nodeCode', basicForm.value.code)
        }
        if (isUserTask.value) {
          const selected = taskPriorityForm.value.value
          const inheriting = selected === TASK_PRIORITY_INHERIT || selected === '' || selected === null || selected === undefined
          const normalized = inheriting ? null : normalizeTaskPriorityValue(selected)
          if (!inheriting && normalized === null) {
            ElMessage.warning('请选择有效的待办优先级')
            return false
          }
          // null 会移除 flowable:priority 属性，使节点恢复“继承流程默认”。
          updateProperty('priority', normalized === null ? null : String(normalized))
        }
        break
      case 'assignee': {
        const emptyPolicyError = validateEmptyAssigneeStrategy(assigneeForm.value.emptyAssigneeStrategy)
        if (emptyPolicyError) {
          ElMessage.warning(emptyPolicyError)
          return false
        }
        const modeling = getModeling()
        if (!modeling) {
          ElMessage.warning('模型未初始化')
          return
        }
        const nextApproverValidation =
          nextApproverConfigEditorRef.value?.validate?.()
          || validateNextApproverSelectionConfig(
            assigneeForm.value.nextApproverSelection
          )
        if (!nextApproverValidation.valid) {
          ElMessage.warning(nextApproverValidation.message)
          return false
        }
        const type = assigneeForm.value.assigneeType
        if (assigneeForm.value.handlingMode === 'SEQUENTIAL'
            && !SEQUENTIAL_ASSIGNEE_TYPES.includes(type)) {
          ElMessage.warning('顺序办理请选择固定人员或接口动态')
          return false
        }

        if (type === NODE_REFERENCE_ASSIGNEE_TYPE) {
          const referenceValidation = validateReferencedNodeAssignment()
          if (!referenceValidation.valid) {
            ElMessage.warning(referenceValidation.message)
            return false
          }
          assigneeForm.value.referencedNodeName =
            referenceValidation.option.nodeName
            || referenceValidation.option.label
        } else if (type === 'user') {
          const users = normalizeUserKeys(assigneeForm.value.candidateUserIds)
          if (isMultiInstance.value && !users.length && !canLeaveMultiInstanceAssignmentEmpty.value) {
            ElMessage.warning('请至少选择一名办理人')
            return false
          }
          assigneeForm.value.candidateUsers = users.join(',')
        } else if (type === 'group') {
          const groupCodes = normalizeUserKeys(
            assigneeForm.value.candidateGroupIds
          )
          if (isMultiInstance.value
              && !groupCodes.length
              && !canLeaveMultiInstanceAssignmentEmpty.value) {
            ElMessage.warning('请至少选择一个用户组')
            return false
          }
          assigneeForm.value.candidateGroups = groupCodes.join(',')
        } else if (type === 'role') {
          const roleCodes = normalizeUserKeys(
            assigneeForm.value.candidateRoleIds
          )
          if (isMultiInstance.value
              && !roleCodes.length
              && !canLeaveMultiInstanceAssignmentEmpty.value) {
            ElMessage.warning('请至少选择一个角色')
            return false
          }
          assigneeForm.value.candidateGroups = roleCodes
            .map(code => `ROLE_${code}`)
            .join(',')
        } else if (type === ENTITY_USER_REFERENCE_ASSIGNEE_TYPE) {
          if (!boundEntity.value?.entityCode) {
            ElMessage.warning('当前流程尚未绑定实体，无法配置实体用户关系字段')
            return false
          }
          if (assigneeForm.value.entityUserReference.schemaVersion === 2
            ? !entityUserPathState.value.valid || entityUserPathState.value.loading
            : !selectedEntityUserReferenceField.value) {
            ElMessage.warning('请选择有效且以用户结束的关系路径，并等待校验完成')
            return false
          }
          const projected = projectedAssigneeFormForPersistence()
          assigneeForm.value.entityUserReference.entityCode =
            boundEntity.value.entityCode
          assigneeForm.value.resolverCode = projected.resolverCode
          assigneeForm.value.resolverDisplayName = projected.resolverDisplayName
          assigneeForm.value.assignmentMode = projected.assignmentMode
          assigneeForm.value.extraParams = projected.extraParams
          assigneeForm.value.extraParamsText = projected.extraParamsText
        } else if (type === RELATIVE_ORG_POSITION_ASSIGNEE_TYPE) {
          const relativePosition = assigneeForm.value.relativePosition
          if (relativePosition.subject === 'ENTITY_USER_FIELD'
              && (relativePosition.entityCode !== boundEntity.value?.entityCode
                || !relativePositionUserFields.value.some(field => field.fieldCode === relativePosition.fieldCode))) {
            ElMessage.warning('请选择流程绑定实体的单选用户字段')
            return false
          }
          if (relativePosition.subject === 'PREDECESSOR_HANDLER'
              && !relativePositionPredecessorOptions.value.some(option => option.nodeId === relativePosition.sourceNodeId)) {
            ElMessage.warning('请选择必经的单人审批节点')
            return false
          }
          const validation = validateRelativeOrgPositionConfig(
            relativePosition,
            { isMultiInstance: isMultiInstance.value }
          )
          if (!validation.valid) {
            ElMessage.warning(validation.message)
            return false
          }
          const projected = projectedAssigneeFormForPersistence()
          assigneeForm.value.resolverCode = projected.resolverCode
          assigneeForm.value.resolverDisplayName = projected.resolverDisplayName
          assigneeForm.value.assignmentMode = projected.assignmentMode
          assigneeForm.value.extraParams = projected.extraParams
          assigneeForm.value.extraParamsText = projected.extraParamsText
        } else if (type === 'interface') {
          if (!assigneeForm.value.resolverCode) {
            ElMessage.warning('请选择支持当前办理方式的人员接口')
            return false
          }
          try {
            assigneeForm.value.extraParams = parseJsonObject(
              assigneeForm.value.extraParamsText,
              '办理人接口 extraParams')
          } catch (error) {
            ElMessage.warning(error.message)
            return false
          }
        }

        if (isMultiInstance.value) {
          if ([
            'interface',
            ENTITY_USER_REFERENCE_ASSIGNEE_TYPE,
            RELATIVE_ORG_POSITION_ASSIGNEE_TYPE
          ].includes(type) || hasGroupTagFilter(assigneeForm.value)) {
            updateAssigneeInterface()
          } else {
            updateExtensionProperty('assigneeInterface', null)
          }
          updateAssigneeConfig()
          updateMultiInstance()
          break
        }

        // 抢占先保存人员范围，进入节点后再按有效人数分配同一条任务。
        const updates = { loopCharacteristics: undefined }
        updateExtensionProperty('multiInstanceConfig', null)
        if (type === 'user') {
          updates.assignee = null
          updates.candidateUsers = assigneeForm.value.candidateUsers || null
          updates.candidateGroups = null
        } else if (type === 'group' && hasGroupTagFilter(assigneeForm.value)) {
          // 有标签时只允许解析出的候选用户，不能残留整组候选权限。
          updates.assignee = null
          updates.candidateUsers = null
          updates.candidateGroups = null
          updateAssigneeInterface()
        } else if (type === 'group' || type === 'role') {
          updates.assignee = null
          updates.candidateUsers = null
          updates.candidateGroups = assigneeForm.value.candidateGroups || null
        } else if ([NODE_REFERENCE_ASSIGNEE_TYPE, ALL_ENABLED_USERS_ASSIGNEE_TYPE].includes(type)) {
          updates.assignee = null
          updates.candidateUsers = null
          updates.candidateGroups = null
        } else if ([
          'interface',
          ENTITY_USER_REFERENCE_ASSIGNEE_TYPE,
          RELATIVE_ORG_POSITION_ASSIGNEE_TYPE
        ].includes(type)) {
          updates.assignee = null
          updates.candidateUsers = null
          updates.candidateGroups = null
          updateAssigneeInterface()
        }
        modeling.updateProperties(toRaw(props.element), updates)
        if (![
          'interface',
          ENTITY_USER_REFERENCE_ASSIGNEE_TYPE,
          RELATIVE_ORG_POSITION_ASSIGNEE_TYPE
        ].includes(type) && !hasGroupTagFilter(assigneeForm.value)) {
          updateExtensionProperty('assigneeInterface', null)
        }
        updateAssigneeConfig()
        break
      }
      case 'service':
        if (serviceForm.value.implementationType === 'rest') {
          if (!restForm.value.url?.trim()) {
            ElMessage.warning('请填写 REST 请求 URL')
            return
          }
          if (restForm.value.contentType === 'multipart/form-data') {
            ElMessage.warning('REST 服务任务暂不支持 multipart/form-data')
            return
          }
          try {
            parseJsonObject(restForm.value.headers, 'REST 请求头')
            parseJsonObject(restForm.value.queryParams, 'REST 查询参数')
            parseJsonObject(restForm.value.resultMapping, 'REST 结果映射')
            if (restForm.value.method !== 'GET'
                && restForm.value.body?.trim()) {
              parseJsonConfig(restForm.value.body, {
                fieldName: 'REST 请求体',
                expectedType: 'object-or-array'
              })
            }
          } catch (error) {
            ElMessage.warning(error.message)
            return
          }
          updateRestConfig()
        } else {
          if (!serviceForm.value.implementation?.trim()) {
            ElMessage.warning('请填写服务任务实现')
            return
          }
          updateServiceImplementation()
          updateExtensionProperty('serviceResultVariable', serviceForm.value.resultVariable)
        }
        break
      case 'send':
        if (!sendForm.value.channels?.length) {
          ElMessage.warning('请至少选择一个发送渠道')
          return
        }
        if (sendForm.value.channels.some(channel => channel !== 'message')) {
          ElMessage.warning('发送任务当前仅支持站内信渠道')
          return
        }
        if (!sendForm.value.to?.trim()) {
          ElMessage.warning('请填写发送任务接收人')
          return
        }
        // 发送任务配置保存到扩展属性
        updateExtensionProperty('sendConfig', JSON.stringify(sendForm.value))
        break
      case 'receive':
        if (receiveForm.value.hasTimeout) {
          if (!Number.isInteger(receiveForm.value.timeout) || receiveForm.value.timeout < 1) {
            ElMessage.warning('接收任务超时时间必须是正整数')
            return
          }
          if (!['MINUTE', 'HOUR', 'DAY'].includes(receiveForm.value.timeoutUnit)) {
            ElMessage.warning('请选择有效的接收任务超时单位')
            return
          }
          if (!['error', 'continue'].includes(receiveForm.value.timeoutAction)) {
            ElMessage.warning('请选择有效的接收任务超时处理方式')
            return
          }
        }
        updateExtensionProperty('receiveConfig', JSON.stringify(receiveForm.value))
        break
      case 'manual':
        updateExtensionProperty('manualConfig', JSON.stringify(manualForm.value))
        break
      case 'rule':
        if (!ruleForm.value.decisionRef?.trim()) {
          ElMessage.warning('请填写业务规则任务的决策表 Key')
          return
        }
        try {
          parseJsonObject(ruleForm.value.inputVariables, '业务规则输入变量')
        } catch (error) {
          ElMessage.warning(error.message)
          return
        }
        updateExtensionProperty('ruleConfig', JSON.stringify(ruleForm.value))
        break
      case 'call':
        if (validateCalledProcessConfig(callForm.value)) {
          ElMessage.warning(validateCalledProcessConfig(callForm.value))
          return
        }
        try {
          parseJsonObject(callForm.value.inputParameters, '调用活动输入参数')
          parseJsonObject(callForm.value.outputParameters, '调用活动输出参数')
        } catch (error) {
          ElMessage.warning(error.message)
          return
        }
        updateExtensionProperty('callConfig', JSON.stringify(callForm.value))
        break
      case 'condition':
        // 根据条件类型执行相应的保存逻辑
        if (conditionForm.value.type === 'interface') {
          let config
          try {
            config = buildSequenceFlowConditionConfig(conditionInterfaceForm.value)
          } catch (error) {
            ElMessage.warning(error.message)
            return
          }
          const modeling = getModeling()
          const moddle = getModdle()
          const source = getSourceElement()
          if (source?.businessObject?.$type === 'bpmn:ParallelGateway') {
            ElMessage.warning('请在并行汇聚后添加条件网关，再配置业务接口')
            return
          }
          if (modeling && moddle) {
            const flow = toRaw(props.element).businessObject
            const condition = moddle.create('bpmn:FormalExpression', { body: buildSequenceFlowConditionExpression(flow.id) })
            if (source && toRaw(source.businessObject)?.default === flow) {
              modeling.updateProperties(toRaw(source), { default: undefined })
            }
            modeling.updateProperties(toRaw(props.element), { conditionExpression: condition })
            updateExtensionProperty('conditionGroupConfig', null)
            updateExtensionProperty('sequenceFlowCondition', JSON.stringify(config))
          }
        } else if (conditionForm.value.type === 'default') {
          // 保存默认流设置
          const modeling = getModeling()
          const source = getSourceElement()
          if (modeling && source) {
            modeling.updateProperties(toRaw(props.element), { conditionExpression: undefined })
            updateExtensionProperty('conditionGroupConfig', null)
            updateExtensionProperty('sequenceFlowCondition', null)
            modeling.updateProperties(toRaw(source), { default: toRaw(props.element).businessObject })
          }
        } else if (conditionForm.value.type === 'expression') {
          if (!conditionParseWarning.value && hasSelectionRoutingCondition(conditionRoot.value)) {
            const expression = getFullExpression()
            if (!expression || expression.length > 1002) {
              ElMessage.warning('请补齐条件组并输入有效的外部编码；条件过长时请缩短编码列表')
              return
            }
          }
          updateExtensionProperty('sequenceFlowCondition', null)
          if (conditionParseWarning.value) {
            ElMessage.info('原条件表达式已保留；转换为条件组后才能进行可视化编辑')
          } else {
            updateCondition()
            const modeling = getModeling()
            const moddle = getModdle()
            const source = getSourceElement()
            const expression = conditionForm.value.expression
            if (modeling && source && toRaw(source.businessObject)?.default === toRaw(props.element).businessObject) {
              modeling.updateProperties(toRaw(source), { default: undefined })
            }
            if (modeling && moddle && expression) {
              const condition = moddle.create('bpmn:FormalExpression', { body: expression })
              modeling.updateProperties(toRaw(props.element), { conditionExpression: condition })
              updateExtensionProperty('conditionGroupConfig', serializeFlowConditionConfig(conditionRoot.value))
            } else if (modeling) {
              modeling.updateProperties(toRaw(props.element), { conditionExpression: undefined })
              updateExtensionProperty('conditionGroupConfig', null)
            }
          }
        } else {
          // 无条件：清除条件表达式和默认流设置
          const modeling = getModeling()
          const source = getSourceElement()
          if (modeling) {
            modeling.updateProperties(toRaw(props.element), { conditionExpression: undefined })
            updateExtensionProperty('conditionGroupConfig', null)
            if (source && toRaw(source.businessObject)?.default === toRaw(props.element).businessObject) {
              modeling.updateProperties(toRaw(source), { default: undefined })
            }
            updateExtensionProperty('sequenceFlowCondition', null)
          }
        }
        staleConditionConfig.value = false
        break
      case 'actions':
        // 流程动作自动保存，无需额外操作
        break
      case 'form':
        if (!updateNodeFormBind()) return false
        break
      case 'approval':
        updateExtensionProperty('approvalConfig', JSON.stringify(approvalForm.value))
        break
      case 'cc': {
        if (ccForm.value.enabled && ccForm.value.timings.length === 0) {
          ElMessage.warning('请至少选择一个知会触发时机')
          return
        }
        if (ccForm.value.enabled && ccForm.value.recipientRules.length === 0) {
          ElMessage.warning('请至少配置一个知会收件人规则')
          return
        }
        let recipientRules
        try {
          recipientRules = normalizeCcRulesForSave()
        } catch (error) {
          ElMessage.warning(error.message)
          return
        }
        const config = {
          ...ccForm.value,
          recipientRules,
          summary: ccForm.value.summary || ccNaturalSummary.value
        }
        updateExtensionProperty('ccConfig', JSON.stringify(config))
        break
      }
      case 'advanced':
        if (!updateAutoSkipConfig(autoSkipConfig)) return false
        if (isUserTask.value) {
          if (!updateSlaConfig()) return false
          if (taskReturnEdited.value) {
            // 仅写入用户主动修改的设置，其他高级配置的保存不会固化默认回退范围。
            const { mode, targetNodeIds } = taskReturnForm.value
            updateExtensionProperty(TASK_RETURN_PROPERTY, JSON.stringify({ mode, targetNodeIds }), true)
            taskReturnEdited.value = false
          }
        }
        break
      default:
        console.warn('未知的配置分区:', section)
        ElMessage.warning('当前页面无需保存')
        return false
    }
    return true
  } catch (error) {
    console.error('保存失败:', error)
    ElMessage.error('保存失败: ' + (error.message || '未知错误'))
    return false
  }
}

async function applyNodeConfiguration() {
  const codeError = validateNodeCode()
  if (codeError) { ElMessage.warning(codeError); return }
  if (isCallActivity.value || (isSubProcess.value && subProcessSource.value === 'existing')) {
    const validation = validateCalledProcessConfig(callForm.value)
    if (validation) { ElMessage.warning(validation); return }
    try {
      parseJsonObject(callForm.value.inputParameters, '调用活动输入参数')
      parseJsonObject(callForm.value.outputParameters, '调用活动输出参数')
    } catch (error) { ElMessage.warning(error.message); return }
  }
  if (isUserTask.value) {
    const returnError = validateTaskReturnConfiguration(taskReturnForm.value, taskReturnOptions.value, taskReturnSupported.value)
    if (returnError) { ElMessage.warning(returnError); return }
  }
  if (isUserTask.value && approvalForm.value.enabled) {
    // 审批选项必须在任何分区写入 bpmn-js 前完成预检，避免后置失败留下半应用状态。
    const approvalValidation = validateApprovalOptionActionCodes(
      approvalForm.value.options
    )
    if (!approvalValidation.valid) {
      ElMessage.warning(approvalValidation.message)
      return
    }
  }
  const autoSkipConfig = isUserTask.value ? validateAndSerializeAutoSkipConfig() : null
  if (isUserTask.value && !autoSkipConfig) return
  for (const section of getConfigurationSections()) {
    if (!applyConfigurationSection(section, autoSkipConfig)) return
  }
  if (isSubProcess.value && subProcessSource.value === 'existing') {
    const modeler = toRaw(props.element)._modeler
    const replacement = replaceWithCalledProcess(modeler, toRaw(props.element), { ...callForm.value })
    // 复用设计器选中入口，让属性面板和动作面板切换到新节点，避免继续编辑已移除的内嵌节点。
    modeler.get('eventBus').fire('element.click', { element: replacement })
  }
  if (isSequenceFlow.value) {
    statusForm.value.conditionExpression = conditionForm.value.type === 'expression'
      ? getFullExpression()
      : ''
    if (!(await saveStatusConfig())) return
  }

  // 节点配置仅写入 bpmn-js 内存模型，尚未落库；落库由顶部“保存草稿”统一完成。
  ElMessage.success('已应用到画布，请点击「保存草稿」完成保存')
  emit('save')
}

/** 从流程模型检查重复编码，覆盖收起的子流程内部节点。 */
function validateNodeCode() {
  if (!supportsNodeCode.value) return ''
  const code = basicForm.value.code.trim()
  basicForm.value.code = code
  if (!code) return ''
  if (!/^[A-Za-z][A-Za-z0-9_]{0,63}$/.test(code)) {
    return '节点编码须以英文字母开头，仅包含英文字母、数字和下划线，最长 64 个字符'
  }
  const node = toRaw(props.element).businessObject
  let process = node
  while (process.$parent && process.$type !== 'bpmn:Process') process = process.$parent
  const flowElements = [...(process.flowElements || [])]
  while (flowElements.length) {
    const candidate = flowElements.pop()
    if (candidate !== node && candidate.$instanceOf('bpmn:FlowNode')
        && getExtensionProperties(candidate).nodeCode?.trim() === code) {
      return `节点编码「${code}」已在当前流程中使用`
    }
    if (candidate.flowElements?.length) flowElements.push(...candidate.flowElements)
  }
  return ''
}

// ========== 连线状态配置相关方法 ==========

/**
 * 加载连线状态配置
 */
async function loadStatusConfig(bo) {
  // 重置表单
  statusForm.value = {
    sourceNodeId: '',
    sourceNodeName: '',
    targetNodeId: '',
    targetNodeName: '',
    entityStatusCode: '',
    conditionExpression: '',
    description: ''
  }
  
  // 获取源节点和目标节点信息
  const sourceRef = bo.sourceRef
  const targetRef = bo.targetRef
  
  statusForm.value.sourceNodeId = sourceRef?.id || ''
  statusForm.value.sourceNodeName = sourceRef?.name || sourceRef?.id || ''
  statusForm.value.targetNodeId = targetRef?.id || ''
  statusForm.value.targetNodeName = targetRef?.name || targetRef?.id || ''
  statusForm.value.conditionExpression = bo.conditionExpression?.body || ''
  
  // 从扩展属性中读取状态配置
  const extProps = getExtensionProperties(bo)
  statusForm.value.entityStatusCode = extProps['entityStatusCode'] || ''
  statusForm.value.description = extProps['statusDescription'] || ''
  
  console.log('加载连线状态配置:', bo.id, '扩展属性:', extProps, '状态码:', statusForm.value.entityStatusCode)
  
  // 如果扩展属性为空，尝试从后端 API 加载（兼容旧数据或发布后的数据）
  if (!statusForm.value.entityStatusCode && props.processId && sourceRef?.id && targetRef?.id) {
    try {
      const backendMappings = await getStatusMappings(props.processId)
      const matching = backendMappings?.find(
        m => m.sourceNodeId === sourceRef.id && m.targetNodeId === targetRef.id
      )
      if (matching) {
        statusForm.value.entityStatusCode = matching.entityStatusCode || ''
        statusForm.value.description = matching.description || ''
        console.log('从后端加载到状态映射:', matching)
      }
    } catch (e) {
      console.warn('从后端加载状态映射失败:', e)
    }
  }
  
  // 加载实体预定义的状态列表（如果 boundEntity 已加载）
  if (boundEntity.value?.entityCode) {
    await loadEntityStatusList()
  }
}

/**
 * 加载实体预定义的状态列表
 */
/**
 * 从指定节点向上追溯，找到最近的用户任务节点（用于网关后的连线）
 * 如果源节点本身就是 UserTask 直接返回；如果是网关则沿唯一的 incoming 继续向上找
 */
function findUpstreamUserTaskBo(nodeBo, visited = new Set()) {
  if (!nodeBo || visited.has(nodeBo.id)) return null
  visited.add(nodeBo.id)

  if (nodeBo.$type === 'bpmn:UserTask') return nodeBo

  const isGateway = nodeBo.$type === 'bpmn:ExclusiveGateway' ||
                    nodeBo.$type === 'bpmn:ParallelGateway' ||
                    nodeBo.$type === 'bpmn:InclusiveGateway'
  if (!isGateway) return null

  const incoming = nodeBo.incoming || []
  // 优先找直接连进来的 UserTask
  for (const seqFlow of incoming) {
    const source = seqFlow.sourceRef
    if (source?.$type === 'bpmn:UserTask') return source
  }
  // 否则递归向上追溯
  for (const seqFlow of incoming) {
    const found = findUpstreamUserTaskBo(seqFlow.sourceRef, visited)
    if (found) return found
  }
  return null
}

/**
 * 加载审批结果选项（用于连线条件中 approved 属性的下拉选择）
 * 只聚合当前连线上游最近用户任务节点配置的审批选项，避免把流程中其他节点的选项混进来
 */
function loadSourceNodeApprovalOptions(bo) {
  sourceNodeApprovalOptions.value = []
  if (!bo) return

  const sourceBo = findUpstreamUserTaskBo(bo.sourceRef)
  if (!sourceBo) {
    console.log('未找到连线上游的用户任务节点，无需加载审批选项:', bo.id)
    return
  }

  const optionMap = new Map()
  const extProps = getExtensionProperties(sourceBo)
  const approvalConfigStr = extProps['approvalConfig']
  if (approvalConfigStr) {
    try {
      const approvalConfig = JSON.parse(approvalConfigStr)
      if (approvalConfig.options && Array.isArray(approvalConfig.options)) {
        approvalConfig.options.forEach(opt => {
          const value = String(opt.value)
          if (!optionMap.has(value)) {
            optionMap.set(value, opt.label || opt.value)
          }
        })
      }
    } catch (e) {
      console.warn('解析源节点审批配置失败:', e)
    }
  }

  sourceNodeApprovalOptions.value = Array.from(optionMap.entries()).map(([value, label]) => ({
    label,
    value
  }))

  console.log('加载审批结果选项:', bo.id, '源节点:', sourceBo.id, '选项:', sourceNodeApprovalOptions.value)
}

async function loadEntityStatusList() {
  // 从流程配置中获取实体编码
  const entityCode = boundEntity.value?.entityCode
  if (!entityCode) {
    console.warn('流程未绑定实体，无法加载状态列表')
    return
  }
  
  try {
    entityStatusList.value = await getEntityStatusList(entityCode) || []
    console.log('加载实体状态列表:', entityStatusList.value)
  } catch (error) {
    console.error('加载实体状态列表失败:', error)
    entityStatusList.value = []
  }
}

// 监听 boundEntity 变化，当流程绑定实体后加载状态列表和实体字段
watch(() => boundEntity.value, async (newVal) => {
  if (!newVal?.id) {
    entityFields.value = []
    return
  }
  // 办理人字段来自绑定实体完整字段集，不能等待当前节点表单完成加载。
  await loadEntityFields()
  if (newVal.entityCode && isSequenceFlow.value) {
    console.log('流程已绑定实体，加载状态列表:', newVal.entityCode)
    await loadEntityStatusList()
  }
}, { immediate: true })

/**
 * 保存状态配置
 */
async function saveStatusConfig() {
  try {
    // 获取选中的状态详情
    const selectedStatus = entityStatusList.value.find(s => s.statusCode === statusForm.value.entityStatusCode)
    
    // 保存到 BPMN 扩展属性
    updateExtensionProperty('entityStatusCode', statusForm.value.entityStatusCode)
    updateExtensionProperty('entityStatusName', selectedStatus?.statusName || '')
    updateExtensionProperty('statusCategory', selectedStatus?.statusCategory || '')
    updateExtensionProperty('statusDescription', statusForm.value.description)
    
    // 同时保存到后端数据库。先合并已有映射，避免单条连线保存覆盖其他连线。
    if (props.processId && boundEntity.value?.entityCode) {
      const currentFlowId = String(props.element?.id || '')
      const existingMappings = await getStatusMappings(props.processId) || []
      const mappings = existingMappings.filter(mapping =>
        String(mapping.sequenceFlowId || '') !== currentFlowId)
      if (statusForm.value.entityStatusCode) {
        mappings.push({
          sequenceFlowId: props.element?.id,
          sourceNodeId: statusForm.value.sourceNodeId,
          sourceNodeName: statusForm.value.sourceNodeName,
          targetNodeId: statusForm.value.targetNodeId,
          targetNodeName: statusForm.value.targetNodeName,
          entityStatusCode: statusForm.value.entityStatusCode,
          description: statusForm.value.description
        })
      }
      if (mappings.length) {
        await saveStatusMappings(props.processId, {
          processKey: '', // 后端会自动补充
          entityCode: boundEntity.value.entityCode,
          mappings
        })
      } else {
        await deleteStatusMappings(props.processId)
      }
    }
    
    emit('update-status-mapping', {
      elementId: props.element?.id,
      sourceNodeId: statusForm.value.sourceNodeId,
      sourceNodeName: statusForm.value.sourceNodeName,
      targetNodeId: statusForm.value.targetNodeId,
      targetNodeName: statusForm.value.targetNodeName,
      entityStatusCode: statusForm.value.entityStatusCode,
      entityStatusName: selectedStatus?.statusName || '',
      statusCategory: selectedStatus?.statusCategory || '',
      conditionExpression: statusForm.value.conditionExpression,
      description: statusForm.value.description
    })
    return true
  } catch (error) {
    console.error('保存状态配置失败:', error)
    ElMessage.error('实体状态保存失败: ' + (error.message || '未知错误'))
    return false
  }
}
</script>

<style scoped>
.node-config-panel { height: 100%; min-height: 0; display: flex; flex-direction: column; overflow: hidden; }
.no-selection { flex: 1; display: flex; align-items: center; justify-content: center; }
.config-tabs {
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  overflow: hidden;
}
.config-tab-nav {
  display: flex;
  flex-shrink: 0;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 0 12px;
  border-bottom: 1px solid #dcdfe6;
  background: #fff;
}

.config-tab-list {
  display: flex;
  min-width: 0;
  overflow-x: auto;
  scrollbar-width: thin;
}

.config-node-type {
  flex-shrink: 0;
  cursor: help;
}

.node-type-info {
  line-height: 1.6;
}

.node-type-info__title {
  margin-bottom: 5px;
  font-weight: 600;
}

.node-type-info__description {
  margin-bottom: 8px;
  color: #606266;
}

.node-type-info__scene {
  display: flex;
  align-items: center;
  gap: 8px;
}

.config-tab-button {
  position: relative;
  flex: 0 0 auto;
  min-width: 72px;
  height: 44px;
  padding: 0 14px;
  border: 0;
  background: transparent;
  color: #303133;
  cursor: pointer;
  font: inherit;
}

.config-tab-button:hover {
  color: #409eff;
}

.config-tab-button.active {
  color: #409eff;
  font-weight: 600;
}

.config-tab-button.active::after {
  position: absolute;
  right: 10px;
  bottom: 0;
  left: 10px;
  height: 2px;
  background: #409eff;
  content: '';
}

.config-tab-button:focus-visible {
  outline: 2px solid #409eff;
  outline-offset: -2px;
}

@media (max-width: 440px) {
  .config-tab-nav {
    padding-inline: 8px;
  }

  .config-tab-button {
    min-width: 0;
    padding-inline: 8px;
    white-space: nowrap;
  }
}

.config-tab-content {
  flex: 1;
  min-height: 0;
  height: auto;
  padding: 15px;
  overflow-x: hidden;
  overflow-y: auto;
  overscroll-behavior: contain;
  scrollbar-gutter: stable;
}

.config-section + .config-section {
  margin-top: 12px;
}

.config-section--actions {
  min-height: 100%;
}
.call-parameter-help {
  width: 100%;
  margin-top: 4px;
  color: var(--el-text-color-regular);
  font-size: 12px;
  line-height: 1.5;
}
.form-status { font-size: 12px; color: #909399; margin-top: 5px; }
.legacy-form-binding-alert { margin-bottom: 12px; }
.custom-component-form-status {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 8px;
  color: #606266;
  font-size: 12px;
}
.assignment-rate-unit { margin-left: 6px; }
.reference-node-id { float: right; margin-left: 12px; color: #909399; font-size: 12px; }
.assignment-picker-row {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
}
.assignment-picker-row > .entity-selector { flex: 1; min-width: 0; }
:global(.node-assignment-dialog > .el-dialog__body) {
  max-height: 66vh;
  overflow-y: auto;
}

.relative-position-summary { margin-bottom: 12px; }
.relative-position-preview { display: flex; flex-direction: column; gap: 10px; width: 100%; }
.relative-position-holder + .relative-position-holder { margin-left: 6px; }
.relative-position-trace { width: 100%; }
:deep(.el-divider__text) { font-size: 12px; color: #909399; }
.unit { margin-left: 8px; color: #606266; }
.code-input :deep(textarea) { font-family: monospace; }
.cc-extra-params-editor {
  display: grid;
  grid-template-columns: 100px minmax(0, 1fr);
  align-items: start;
  gap: 8px;
  margin-top: 8px;
}

.actions-section { display: flex; flex-direction: column; gap: 10px; }
.actions-header { display: flex; justify-content: space-between; align-items: center; }
.action-alert { margin-bottom: 10px; }
.alert-content { display: flex; align-items: center; gap: 10px; }
.actions-list { display: flex; flex-direction: column; gap: 8px; max-height: 400px; overflow-y: auto; }
.action-item { display: flex; align-items: center; gap: 10px; padding: 10px; border: 1px solid #e4e7ed; border-radius: 4px; background-color: #fafafa; }
.action-item.disabled { opacity: 0.6; background-color: #f5f5f5; }
.action-sort { display: flex; flex-direction: column; align-items: center; gap: 2px; }
.sort-number { font-size: 12px; font-weight: bold; color: #606266; }
.action-content { flex: 1; min-width: 0; }
.action-name { font-weight: 500; font-size: 14px; margin-bottom: 5px; }
.action-detail { display: flex; align-items: center; gap: 8px; }
.interface-info { font-size: 12px; color: #909399; font-family: monospace; }
.action-ops { display: flex; gap: 5px; }
.action-params-list { display: flex; flex-direction: column; gap: 8px; width: 100%; }
.action-param-row { width: 100%; }
.action-param-actions { display: flex; justify-content: flex-end; }

/* 表单选择相关样式 */
.node-form-controls {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
}

.node-form-select {
  flex: 1;
  min-width: 0;
}

.node-form-controls > .el-switch {
  flex-shrink: 0;
}

@media (max-width: 360px) {
  .node-form-item {
    display: block;
  }

  .node-form-item :deep(.el-form-item__label) {
    justify-content: flex-start;
  }
}

.form-option { display: flex; align-items: center; gap: 8px; }
.form-name { font-weight: 500; }


.preview-field { display: flex; align-items: center; gap: 8px; padding: 6px 8px; background-color: #fff; border-radius: 3px; border: 1px solid #e4e7ed; }
.preview-field.required { border-left: 3px solid #f56c6c; }
.preview-field.readonly { border-left: 3px solid #e6a23c; }
.field-label { font-weight: 500; min-width: 80px; }
.field-type { color: #909399; font-size: 12px; }

/* Tab 页脚保存按钮 */
.tab-footer {
  display: flex;
  flex-shrink: 0;
  justify-content: center;
  padding: 12px 15px;
  border-top: 1px solid #e4e7ed;
  background: #fff;
  box-shadow: 0 -4px 12px rgba(31, 45, 61, 0.06);
}

/* 条件配置样式 */
.condition-variables {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.variable-tag {
  cursor: pointer;
  transition: all 0.2s;
}

.variable-tag:hover {
  transform: translateY(-1px);
  box-shadow: 0 2px 4px rgba(0,0,0,0.1);
}

.variable-tag .var-desc {
  font-size: 11px;
  color: #909399;
  margin-left: 4px;
  font-weight: normal;
}

.operator-ref {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.op-group {
  display: flex;
  align-items: center;
  gap: 8px;
}

.op-group .el-tag {
  min-width: 36px;
  text-align: center;
  font-family: monospace;
}

.op-desc {
  font-size: 12px;
  color: #909399;
  margin-left: 8px;
}

.condition-group-editor {
  margin-bottom: 15px;
}

.condition-parse-warning {
  margin-bottom: 12px;
}

.expression-preview {
  margin-top: 15px;
}

.expression-preview :deep(.el-input__inner),
.expression-preview :deep(.el-textarea__inner) {
  font-family: monospace;
  color: #409eff;
}

.hint-icon {
  margin-left: 4px;
  color: #909399;
  cursor: help;
  vertical-align: middle;
}

.script-toolbar {
  margin-bottom: 6px;
  display: flex;
  gap: 8px;
}

.script-test-result {
  margin-top: 8px;
}

.script-test-result .test-result-content {
  margin-top: 6px;
}

.script-test-result .result-item {
  margin-bottom: 6px;
  display: flex;
  align-items: flex-start;
  flex-wrap: wrap;
  gap: 4px;
}

.script-test-result .result-label {
  font-size: 12px;
  color: #606266;
  min-width: 70px;
}

/* 审批配置样式 */
.approval-settings-row {
  display: grid;
  grid-template-columns: max-content minmax(0, 1fr);
  column-gap: 16px;
}

@media (max-width: 360px) {
  .approval-settings-row :deep(.el-form-item) {
    display: block;
  }

  .approval-settings-row :deep(.el-form-item__label) {
    padding-right: 0;
  }
}

.approval-options-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.approval-option-item {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, .85fr) minmax(0, 1.5fr) max-content;
  align-items: center;
  gap: 8px;
  background-color: #f5f7fa;
  border-radius: 4px;
  padding: 10px;
  border: 1px solid #e4e7ed;
}
.approval-fields-help {
  margin: 0 0 10px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}
.approval-option-actions {
  display: flex;
  align-items: center;
  gap: 6px;
  padding: 2px 4px;
  background-color: #f0f2f5;
  border-radius: 4px;
}
.approval-option-actions :deep(.el-button + .el-button) {
  margin-left: 0;
}

.cc-rule-row {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 10px;
  border: 1px solid #e4e7ed;
  border-radius: 4px;
  background: #f8f9fb;
}

.cc-rule-block {
  margin-bottom: 10px;
}

.cc-extra-params {
  margin-top: 6px;
}

.script-test-result .result-vars {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}

.script-test-result .var-tag {
  font-family: monospace;
}

.script-test-result .test-error {
  font-size: 12px;
  color: #f56c6c;
  margin-top: 4px;
  word-break: break-all;
}
</style>
