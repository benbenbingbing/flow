<template>
  <div
    v-loading="discardDraftLoading || initializing"
    class="entity-form-design"
  >
    <div class="design-header">
      <div class="header-left">
        <span class="title">{{ form.formName || '新建表单' }}<template v-if="form.formKey">（{{ form.formKey }}）</template></span>
        <el-tag v-if="entityInfo.entityName" size="small" type="info">{{ entityInfo.entityName }}</el-tag>
      </div>
      <div class="header-right">
        <el-tooltip :content="draftStatus.label" placement="bottom">
          <el-tag :type="hasUnsavedLocalChanges() ? 'warning' : draftStatus.type" effect="plain">
            {{ hasUnsavedLocalChanges() ? '未保存' : draftStatusLabel }}
          </el-tag>
        </el-tooltip>
        <el-button
          v-if="canDiscardDraft"
          link
          type="danger"
          :loading="discardDraftLoading"
          :disabled="discardDraftLoading || saving || initializing || gridResizeInProgress"
          @click="handleDiscardDraft"
        >
          撤销
        </el-button>
        <el-button
          link
          :loading="runtimeCodeLoading"
          :disabled="initializing"
          @click="openRuntimeCode"
        >
          <el-icon><Document /></el-icon>代码
        </el-button>
        <el-button
          link
          :disabled="isCustomRendererMode && !form.customComponent"
          @click="showPreview = true"
        >
          <el-icon><View /></el-icon>预览
        </el-button>
        <el-divider direction="vertical" />
        <el-button @click="openFormSettings('basic')">
          <el-icon><Setting /></el-icon>设置
        </el-button>
        <el-dropdown v-if="!isCustomRendererMode" trigger="click" @command="handleAddNodeCommand">
          <el-button type="primary">
            <el-icon><Plus /></el-icon>节点
          </el-button>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item command="SECTION_TITLE">节</el-dropdown-item>
              <el-dropdown-item command="SECTION">区块</el-dropdown-item>
              <el-dropdown-item command="GRID">栅格</el-dropdown-item>
              <el-dropdown-item command="TAB_SET">Tab 集合</el-dropdown-item>
              <el-dropdown-item command="TAB">Tab 页</el-dropdown-item>
              <el-dropdown-item command="COLLAPSE">折叠面板</el-dropdown-item>
              <el-dropdown-item command="TEXT">说明文本</el-dropdown-item>
              <el-dropdown-item command="ACTION_SLOT">动作插槽</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
        <el-button
          type="primary"
          :loading="saving"
          :disabled="discardDraftLoading || gridResizeInProgress"
          @click="handleSave"
        >
          <el-icon><Check /></el-icon>保存全部
        </el-button>
        <el-button
          type="success"
          plain
          :disabled="!isEdit || discardDraftLoading || gridResizeInProgress"
          @click="handlePublish"
        >
          发&nbsp;&nbsp;布
        </el-button>
      </div>
    </div>

    <el-alert
      v-if="isSystemEntity"
      title="平台系统表结构只读。这里仅配置详情查看布局、中文标签、分组、页签、格式化与显隐。"
      type="warning"
      :closable="false"
      show-icon
      class="system-config-alert"
    />

    <div v-if="!isCustomRendererMode" class="design-body">
      <div class="field-panel">
        <div class="field-search">
          <el-input v-model="fieldSearch" placeholder="搜索字段" size="small" clearable>
            <template #prefix><el-icon><Search /></el-icon></template>
          </el-input>
        </div>
        <div class="field-list">
          <div
            v-for="field in filteredEntityFields"
            :key="field.id"
            class="field-item"
            :class="{ disabled: isFieldInForm(field) }"
            @click="addField(field)"
          >
            <el-icon><Document /></el-icon>
            <div class="field-info">
              <div class="field-name">{{ field.fieldName }}</div>
              <div class="field-code">{{ field.fieldCode }}</div>
            </div>
            <div class="field-tags">
              <el-tag v-if="isFieldInForm(field)" type="info" size="small" class="added-tag">已添加</el-tag>
              <el-tag size="small" class="type-tag">{{ field.fieldType }}</el-tag>
            </div>
          </div>
          <FormRelationPicker
            :source-entity="entityInfo"
            :owner-id="form.id"
            :compositions="relatedContents"
            draft-mode
            @draft-added="addRelatedContentDraft"
            @edit-node-settings="openCompositionProperties"
            :nodes="formFields"
            @saved="handleRelationContentSaved"
            @edit="openRelatedContent"
            @open-properties="openRelatedContentProperties"
            @add-editor="addRelationEditor"
            @edit-node="openFieldProperties"
          />
        </div>
      </div>

      <div class="canvas-panel">
        <div class="form-canvas-wrapper">
          <div class="form-canvas" :class="form.layoutType">
            <div v-if="formFields.length" class="form-drag-guide">
              <el-icon><Rank /></el-icon>
              <span>长按节点卡片后拖动可调整位置。拖拽右缘调整栅格宽度，已有节点松手即保存。</span>
            </div>
            <div v-if="formFields.length === 0 && !inlineRelationContents.length" class="empty-tip">
              <el-empty description="点击左侧字段或实体关系添加到表单">
                <template #image>
                  <el-icon :size="60" color="#dcdfe6"><DocumentAdd /></el-icon>
                </template>
              </el-empty>
            </div>
            
            <el-form
              v-if="formFields.length"
              :label-width="formLabelWidth"
              :label-position="formLabelPosition"
              :size="formComponentSize"
              class="design-form"
            >
              <FormNodeDraggableList
                :items="rootDesignNodes"
                parent-id=""
                :can-drop="canDropNode"
                :disabled="canvasNodeDragDisabled"
                zone-class="root-design-drop-zone"
                @drop="handleNodeDrop"
              >
                <template #item="{ element: field, index }">
                  <FormNodeDesignItem
                    :node="field"
                    :sibling-index="index"
                    :sibling-count="rootDesignNodes.length"
                    :selected-node-id="selectedField?.id"
                    :layout-type="form.layoutType"
                    :children-for="designChildrenFor"
                    :node-span-for="getNodeSpan"
                    :node-style-for="getNodeDesignStyle"
                    :legacy-node-type="legacyNodeType"
                    :node-label="nodeLabel"
                    :action-buttons="viewConfig.actionBar.customButtons"
                    :related-contents="relatedContents"
                    @edit-related-content="openRelatedContent"
                    @open-related-properties="openRelatedContentProperties"
                    @remove-related-content="removeRelatedContent"
                    :can-drop-node="canDropNode"
                    :drag-disabled="canvasNodeDragDisabled"
                    @select="selectField"
                    @open-properties="openFieldProperties"
                    @move="moveNode"
                    @remove="removeNode"
                    @drop="handleNodeDrop"
                  />
                </template>
              </FormNodeDraggableList>
            </el-form>
            <RelationContentDesignPreview
              v-for="item in inlineRelationContents"
              :key="item.id || item.compositionKey"
              :composition="item" editable
              @edit="openRelatedContent"
              @open-properties="openRelatedContentProperties"
              @remove="removeRelatedContent"
            />
            <FormNodeDraggableList
              v-if="inlineRelationContents.length" :items="[]" parent-id=""
              :can-drop="canDropNode" :disabled="canvasNodeDragDisabled"
              zone-class="root-design-drop-zone"
              @drop="handleNodeDrop({ ...$event, newIndex: designChildrenFor('').length, afterRelatedContents: inlineRelationContents })"
            >
              <template #footer><div class="design-container-empty">拖拽节点到子表单下方</div></template>
            </FormNodeDraggableList>
          </div>
        </div>
      </div>


    </div>

    <FormCustomRendererWorkspace
      v-else
      :custom-component="form.customComponent"
      :custom-component-version="form.customComponentVersion"
      :custom-component-snapshot-version="form.customComponentSnapshotVersion"
      :selected-custom-form-catalog-option="selectedCustomFormCatalogOption"
      :selected-custom-form-schema="selectedCustomFormSchema"
      :custom-form-available="customFormAvailable"
      :inactive-node-count="formFields.length"
      :custom-form-button-count="customFormButtonCount"
      :preview-form="previewForm"
      :preview-mode="previewMode"
      :preview-mode-options="previewModeOptions"
      :preview-actions="previewActions"
      :preview-footer-actions="previewFooterActions"
      :entity-info="entityInfo"
      :entity-fields="entityFields"
      :system-entity="isSystemEntity"
      @update:preview-mode="previewMode = $event"
      @open-form-settings="openFormSettings"
      @open-form-extension-config="showFormExtensionConfig = true"
      @open-extension-management="openExtensionManagement"
      @refresh-extension-catalog="refreshExtensionCatalog"
      @preview-action="handlePreviewAction"
    />



      <el-drawer
        v-model="propertyDrawerVisible"
        :title="selectedPropertyTitle"
        direction="rtl"
        size="50vw"
        append-to-body
        class="node-property-drawer"
      >
        <template #header="{ titleId, titleClass }">
          <div class="node-property-heading">
            <span
              :id="titleId"
              :class="[titleClass, 'node-property-heading-title']"
              :title="selectedPropertyTitle"
            >{{ selectedPropertyTitle }}</span>
            <template v-if="selectedField || selectedRelatedContent">
              <el-tag size="small" effect="plain">{{ selectedRelatedContent ? (selectedRelatedContent.config.target.contentType === 'LIST' ? '关联列表' : '关联表单') : selectedNodeTypeLabel }}</el-tag>
              <el-tag
                size="small"
                :type="selectedPropertyDirty ? 'warning' : 'success'"
                effect="plain"
              >
                {{ selectedPropertyDirty ? '未保存' : '已保存' }}
              </el-tag>
            </template>
          </div>
        </template>
        <template v-if="selectedRelatedContent">
          <el-tabs v-model="activeNodeSettingsTab" class="node-settings-tabs" stretch>
            <el-tab-pane v-for="tab in availableNodeSettingsTabs" :key="tab.value" :label="tab.label" :name="tab.value" />
          </el-tabs>
          <el-scrollbar class="node-property-scrollbar">
            <el-config-provider size="small">
              <RelatedContentConfigDialog v-loading="saving || savingNode" :key="selectedRelatedKey" class="related-content-property-editor" embedded owner-type="FORM" :owner-id="form.id || ''" :model-value="selectedRelatedContent" :settings-tab="activeNodeSettingsTab" :source-entity="entityInfo" :source-fields="entityFields" :source-content-fields="formFields" :anchor-options="relatedContentAnchorOptions" :existing-count="relatedContents.length" @draft-change="updateRelatedContentDraft" />
            </el-config-provider>
          </el-scrollbar>
        </template>
        <template v-else-if="selectedField">
          <el-tabs
            v-model="activeNodeSettingsTab"
            class="node-settings-tabs"
            stretch
          >
            <el-tab-pane
              v-for="tab in availableNodeSettingsTabs"
              :key="tab.value"
              :label="tab.label"
              :name="tab.value"
            />
          </el-tabs>
          
          <el-scrollbar class="node-property-scrollbar">
            <el-form label-width="90px" size="small" class="property-form" :disabled="saving || savingNode">
              <SettingsSection
                v-show="activeNodeSettingsTab === 'basic'"
                title="基础属性"
                description="当前节点最常修改的显示、组件、占位和状态配置"
                :default-expanded="true"
                primary
              >
                <template #summary>
                  <el-tag size="small" type="primary">{{ selectedNodeTypeLabel }}</el-tag>
                </template>

                <SettingsFormItem v-if="!isSubFormField(selectedField)" :disabled="!canEditNodeLabel" disabled-reason="当前节点不支持显示标签" :label="isSelectedSection ? '节标题' : '显示标签'">
                  <el-input v-model="selectedField.fieldLabel" />
                </SettingsFormItem>

                <SettingsFormItem :disabled="!isFieldNode" disabled-reason="仅实体字段支持帮助说明" label="帮助说明">
                  <div class="help-text-setting">
                    <el-radio-group
                      v-model="selectedField.helpTextMode"
                      size="small"
                      @change="handleHelpTextModeChange"
                    >
                      <el-radio-button value="INHERIT">继承字段说明</el-radio-button>
                      <el-radio-button value="CUSTOM">自定义</el-radio-button>
                      <el-radio-button value="NONE">不显示</el-radio-button>
                    </el-radio-group>
                    <el-input
                      v-if="selectedField.helpTextMode === 'CUSTOM'"
                      v-model="selectedField.helpText"
                      type="textarea"
                      :rows="2"
                      maxlength="500"
                      show-word-limit
                      placeholder="展示在标签问号中的补充说明"
                    />
                    <p v-else-if="selectedField.helpTextMode === 'INHERIT'" class="help-text-hint">
                      {{ selectedField.inheritedHelpText || '该字段尚未维护帮助说明，表单上不显示问号' }}
                    </p>
                    <p v-else class="help-text-hint">本表单不显示该字段的说明</p>
                  </div>
                </SettingsFormItem>

                <SettingsCapability :disabled="!isEditableFieldNode" reason="当前节点不支持选择组件">
                  <el-form-item label="组件类型">
                    <div class="component-type-row">
                      <el-select v-model="selectedField.componentType" aria-label="组件类型" filterable :disabled="selectedSystemStatus" @change="handleCompatibleComponentChange">
                        <el-option-group v-for="group in formComponentOptionGroups" :key="group.label" :label="group.label">
                          <el-option
                            v-for="option in group.options"
                            :key="option.value"
                            :label="option.label"
                            :value="option.value"
                          />
                        </el-option-group>
                      </el-select>
                      <template v-if="canConfigureSelectedComponent">
                        <el-button type="primary" link aria-haspopup="dialog" @click="openComponentConfig">组件配置</el-button>
                        <el-tag v-if="selectedComponentConfigIssue" :title="selectedComponentConfigIssue" size="small" type="warning" effect="plain" disable-transitions>待配置</el-tag>
                      </template>
                    </div>
                  </el-form-item>
                </SettingsCapability>

                <el-form-item v-if="selectedSystemStatus" label="选项来源">实体状态</el-form-item>

                <SettingsCapability :disabled="!isFieldNode" reason="仅实体字段支持占位提示">
                  <el-form-item label="占位提示">
                    <el-input v-model="selectedField.placeholder" placeholder="提示文字" />
                  </el-form-item>
                </SettingsCapability>
                <FormNodeDefaultValue
                  v-if="isFieldNode"
                  :field="selectedField"
                  :fields="entityFields"
                  :view-config="viewConfig"
                  :interfaces="interfacesByUsage.FIELD_DEFAULT || []"
                />

                <SettingsFormItem
                  :disabled="!canConfigureSelectedWordLimit" disabled-reason="仅文本输入和多行文本组件支持显示字数"
                  label="显示字数"
                >
                  <el-switch
                    :model-value="selectedWordLimitVisible"
                    @update:model-value="updateSelectedNodeConfig('showWordLimit', $event)"
                  />
                </SettingsFormItem>

                <SettingsFormItem :disabled="!isFieldNode" disabled-reason="仅实体字段支持此配置">
                  <template #label>
                    <ConfigHelpLabel
                      label="字段状态"
                      content="显示：默认隐藏 → 模式显示权限 → 条件显示；编辑：整表只读 → 查看模式 → 默认只读 → 模式编辑权限 → 条件禁用；必填：默认必填与条件必填任一成立即生效。"
                    />
                  </template>
                  <div class="checkbox-group">
                    <el-checkbox
                      v-model="selectedField.isRequired"
                      :true-label="1"
                      :false-label="0"
                      :disabled="selectedEntityFieldRequired"
                    >默认必填</el-checkbox>
                    <el-checkbox v-model="selectedField.isReadonly" :true-label="1" :false-label="0">默认只读</el-checkbox>
                    <el-checkbox v-model="selectedField.isHidden" :true-label="1" :false-label="0">默认隐藏</el-checkbox>
                  </div>
                </SettingsFormItem>

                <SettingsFormItem label="栅格宽度" :disabled="!canEditGridSpan" disabled-reason="仅可设置宽度的节点在栅格布局中支持此配置">
                  <el-slider :model-value="selectedField.gridSpan" @update:model-value="canEditGridSpan && (selectedField.gridSpan = $event)" :min="1" :max="24" :disabled="gridResizeInProgress" show-stops />
                </SettingsFormItem>
              </SettingsSection>

              <SettingsSection
                :disabled="!canConfigureSelectedNodeModeAccess"
                disabled-reason="当前节点不支持运行模式显示"
                v-show="activeNodeSettingsTab === 'basic'"
                :title="isFieldNode ? '运行模式权限' : '运行模式显示'"
                :description="isFieldNode ? '分别控制新增、编辑、审批和查看模式下的显示与编辑' : '控制整个节点及其内部内容在新增、编辑、审批和查看时是否显示'"
              >
                <template #summary>
                  <el-tag size="small" type="info">4 种运行模式</el-tag>
                </template>

                <div class="mode-access-grid">
                  <div v-for="modeOption in modeOptions" :key="modeOption.value" class="mode-access-row">
                    <span>{{ modeOption.label }}</span>
                    <el-checkbox
                      :model-value="getModeAccessValue(modeOption.value, 'visible')"
                      @change="updateModeAccess(modeOption.value, 'visible', $event)"
                    >显示</el-checkbox>
                    <el-checkbox
                      v-if="isFieldNode"
                      :disabled="modeOption.editable === false"
                      :model-value="modeOption.editable !== false && getModeAccessValue(modeOption.value, 'editable')"
                      @change="updateModeAccess(modeOption.value, 'editable', $event)"
                    >可编辑</el-checkbox>
                  </div>
                </div>
                <div v-if="isFieldNode" class="mode-access-tip">
                  审批可编辑：字段在审批办理时的默认编辑权限，流程节点开启“强制只读”后本配置不生效。
                  查看模式固定只读，仅控制字段是否显示。
                </div>
              </SettingsSection>

              <SettingsSection
                v-show="activeNodeSettingsTab === 'basic'"
                title="条件模式权限"
                :description="isFieldNode ? '配置字段的条件显示、条件必填和条件禁用' : '按条件控制整个节点及其内部内容是否显示'"
              >
                <FormNodeStateConditions
                  :visibility-only="!isFieldNode"
                  :field="selectedField"
                  :fields="entityFields"
                />
              </SettingsSection>

              <SettingsSection
                v-show="activeNodeSettingsTab === 'basic'"
                title="布局与层级"
                class="node-layout-settings"
                description="说明内容、父子层级、栅格参数和容器外观"
                :default-expanded="canConfigureSelectedContainerAppearance || isTabNode || ['GRID', 'TAB_SET', 'COLLAPSE', 'TEXT'].includes(selectedNodeType)"
              >
                <template #summary>
                  <el-tag size="small" type="info">{{ selectedNodeTypeLabel }}</el-tag>
                </template>

                <SettingsFormItem
                  :disabled="selectedNodeType !== 'TEXT'" disabled-reason="仅文本说明节点支持此配置"
                  :label="isSectionTitleNode ? '节名称' : '说明内容'"
                >
                  <el-input
                    :model-value="selectedNodeConfig.text || selectedNodeConfig.content || ''"
                    :type="isSectionTitleNode ? 'text' : 'textarea'"
                    :rows="isSectionTitleNode ? undefined : 4"
                    :placeholder="isSectionTitleNode ? '请输入节名称' : '请输入说明内容'"
                    @update:model-value="updateSelectedNodeConfig('text', $event)"
                  />
                </SettingsFormItem>

                <el-form-item
                  :label="isTabNode ? '所属 Tab 集合' : '父容器'"
                  :required="isTabNode"
                >
                  <template #label>
                    <ConfigHelpLabel
                      :label="isTabNode ? '所属 Tab 集合' : '父容器'"
                      :content="selectedParentHelp"
                    />
                  </template>
                  <el-select
                    :model-value="selectedParentValue"
                    :placeholder="isTabNode ? '请选择 Tab 集合' : '请选择父容器'"
                    filterable
                    style="width: 100%"
                    no-data-text="没有可用的父容器"
                    @change="handleParentChange"
                  >
                    <el-option
                      v-if="canMoveSelectedNodeToRoot"
                      label="表单根节点"
                      :value="ROOT_PARENT_VALUE"
                    />
                    <el-option
                      v-for="parent in availableParentNodes"
                      :key="parent.id"
                      :label="parent.label"
                      :value="parent.id"
                    />
                  </el-select>
                </el-form-item>

                <SettingsFormItem :disabled="selectedNodeType !== 'GRID'" disabled-reason="仅栅格容器支持此配置" label="列间距">
                  <el-input-number
                    :model-value="Number(selectedNodeConfig.gutter || 16)"
                    :min="0"
                    :max="48"
                    @update:model-value="updateSelectedNodeConfig('gutter', $event)"
                  />
                </SettingsFormItem>
                <SettingsFormItem :disabled="selectedNodeType !== 'GRID'" disabled-reason="仅栅格容器支持此配置" label="默认跨度">
                  <el-input-number
                    :model-value="Number(selectedNodeConfig.defaultSpan || 12)"
                    :min="1"
                    :max="24"
                    @update:model-value="updateSelectedNodeConfig('defaultSpan', $event)"
                  />
                </SettingsFormItem>
                <SettingsFormItem :disabled="selectedNodeType !== 'TAB_SET'" disabled-reason="仅 Tab 集合支持此配置" label="页签位置">
                  <el-select
                    :model-value="selectedNodeConfig.tabPosition || 'top'"
                    @update:model-value="updateSelectedNodeConfig('tabPosition', $event)"
                  >
                    <el-option label="顶部" value="top" />
                    <el-option label="左侧" value="left" />
                    <el-option label="右侧" value="right" />
                    <el-option label="底部" value="bottom" />
                  </el-select>
                </SettingsFormItem>
                <SettingsFormItem :disabled="selectedNodeType !== 'TAB_SET'" disabled-reason="仅 Tab 集合支持此配置" label="默认页签">
                  <el-select
                    :model-value="selectedNodeConfig.defaultActiveTabKey || ''"
                    clearable
                    placeholder="首个可见页签"
                    @update:model-value="updateSelectedNodeConfig('defaultActiveTabKey', $event || undefined)"
                  >
                    <el-option
                      v-for="tab in designChildrenFor(selectedField.id).filter(item => item.nodeType === 'TAB')"
                      :key="tab.id"
                      :label="nodeLabel(tab)"
                      :value="tab.nodeKey || tab.id"
                    />
                  </el-select>
                  <div class="form-tip">
                    使用稳定页签标识；页签删除、隐藏或无权限时自动降级到首个可见页签。
                  </div>
                </SettingsFormItem>

                <SettingsFormItem :disabled="selectedNodeType !== 'COLLAPSE'" disabled-reason="仅折叠容器支持此配置" label="默认展开">
                  <el-switch
                    :model-value="selectedNodeConfig.defaultExpanded !== false"
                    @update:model-value="updateSelectedNodeConfig('defaultExpanded', $event)"
                  />
                </SettingsFormItem>
                <SettingsFormItem :disabled="selectedNodeType !== 'COLLAPSE'" disabled-reason="仅折叠容器支持此配置" label="手风琴模式">
                  <el-switch
                    :model-value="selectedNodeConfig.accordion === true"
                    @update:model-value="updateSelectedNodeConfig('accordion', $event)"
                  />
                </SettingsFormItem>
                <SettingsFormItem
                  :disabled="!canConfigureSelectedContainerAppearance" disabled-reason="仅容器节点支持外观配置"
                  label="保留内边距"
                >
                  <el-switch
                    aria-label="保留容器内边距"
                    :model-value="selectedContainerAppearance.showPadding"
                    @update:model-value="updateSelectedNodeConfig('showPadding', $event)"
                  />
                  <span class="field-help">
                    关闭后子节点贴合当前容器，适合多层嵌套。
                  </span>
                </SettingsFormItem>
                <SettingsFormItem
                  :disabled="!canConfigureSelectedContainerAppearance" disabled-reason="仅容器节点支持外观配置"
                  label="显示边框线"
                >
                  <el-switch
                    aria-label="显示容器边框线"
                    :model-value="selectedContainerAppearance.showBorder"
                    @update:model-value="updateSelectedNodeConfig('showBorder', $event)"
                  />
                  <span class="field-help">
                    关闭后仅隐藏业务边框，选中和拖拽提示仍保留。
                  </span>
                </SettingsFormItem>
                <div class="form-tip">
                  同级排序请在画布中调整，技术标识和节点类型不可直接修改。
                </div>
              </SettingsSection>

              <SettingsSection
                :disabled="!canConfigureSelectedNodeValidation"
                disabled-reason="当前字段类型不支持长度、数值范围、格式或正则校验"
                v-show="activeNodeSettingsTab === 'rules'"
                title="校验规则"
                description="不适用于当前字段类型的规则置灰，悬停可查看原因"
              >
                <template #summary>
                  <el-tag size="small" :type="selectedValidationRuleCount ? 'success' : 'info'">
                    {{ selectedValidationRuleCount ? `${selectedValidationRuleCount} 项规则` : '未配置' }}
                  </el-tag>
                </template>

                <div class="validation-rules-grid">
                  <SettingsFormItem
                    :disabled="!(selectedValidationCapabilities.length)" disabled-reason="仅文本类型支持长度校验"
                    label="最小长度"
                  >
                    <el-input-number
                      :model-value="selectedValidationConfig.minLength"
                      :min="0"
                      :max="20000"
                      @update:model-value="updateValidationConfig('minLength', $event)"
                    />
                  </SettingsFormItem>
                  <SettingsFormItem
                    :disabled="!(selectedValidationCapabilities.length)" disabled-reason="仅文本类型支持长度校验"
                    label="最大长度"
                  >
                    <el-input-number
                      :model-value="selectedValidationMaxLength"
                      :min="0"
                      :max="20000"
                      @update:model-value="updateValidationConfig('maxLength', $event)"
                    />
                  </SettingsFormItem>
                  <SettingsFormItem
                    :disabled="!(selectedValidationCapabilities.range)" disabled-reason="仅数值类型支持范围校验"
                    label="最小值"
                  >
                    <el-input-number
                      :model-value="selectedValidationConfig.min"
                      @update:model-value="updateValidationConfig('min', $event)"
                    />
                  </SettingsFormItem>
                  <SettingsFormItem
                    :disabled="!(selectedValidationCapabilities.range)" disabled-reason="仅数值类型支持范围校验"
                    label="最大值"
                  >
                    <el-input-number
                      :model-value="selectedValidationConfig.max"
                      @update:model-value="updateValidationConfig('max', $event)"
                    />
                  </SettingsFormItem>
                  <SettingsFormItem
                    :disabled="!(selectedValidationCapabilities.format)" disabled-reason="仅文本类型支持格式校验"
                    label="格式"
                  >
                    <el-select
                      :model-value="selectedValidationConfig.format || ''"
                      clearable
                      style="width: 100%"
                      @update:model-value="updateValidationConfig('format', $event)"
                    >
                      <el-option label="邮箱" value="EMAIL" />
                      <el-option label="手机号" value="PHONE" />
                      <el-option label="URL" value="URL" />
                    </el-select>
                  </SettingsFormItem>
                  <SettingsFormItem
                    :disabled="!(selectedValidationCapabilities.pattern)" disabled-reason="仅文本类型支持正则校验"
                    :error="selectedPatternError"
                  >
                    <template #label>
                      <ConfigHelpLabel
                        label="正则"
                        content="输入 JavaScript/Java 通用的正则表达式本体，不要添加 / 包裹。需要校验完整内容时请使用 ^ 和 $；与“格式”同时配置时必须全部通过。"
                      />
                    </template>
                    <div class="regex-validation-editor">
                      <div class="regex-pattern-row">
                        <el-input
                          :model-value="selectedValidationConfig.pattern || ''"
                          clearable
                          :maxlength="500"
                          placeholder="例如：^[A-Z][A-Z0-9_]*$"
                          @update:model-value="updateValidationConfig('pattern', $event)"
                        />
                        <el-button
                          type="primary"
                          link
                          :aria-expanded="regexTestVisible"
                          @click="toggleRegexTest"
                        >
                          test
                        </el-button>
                      </div>
                      <div v-if="regexTestVisible" class="regex-test-row">
                        <el-input
                          v-model="regexTestValue"
                          clearable
                          :disabled="isRegexTestInputDisabled"
                          placeholder="输入测试文本"
                          @update:model-value="regexTestTouched = true"
                        />
                        <el-icon
                          v-if="regexTestResult !== null"
                          :class="[
                            'regex-test-result',
                            regexTestResult ? 'is-match' : 'is-mismatch'
                          ]"
                          :title="regexTestResult ? '匹配成功' : '不匹配'"
                        >
                          <CircleCheck v-if="regexTestResult" />
                          <CircleClose v-else />
                        </el-icon>
                      </div>
                      <div
                        v-if="regexTestVisible && isRegexTestInputDisabled"
                        class="regex-test-hint"
                      >
                        请先输入有效的正则表达式
                      </div>
                    </div>
                  </SettingsFormItem>
                </div>
              </SettingsSection>

              <SettingsSection
                v-if="isFieldNode"
                v-show="activeNodeSettingsTab === 'rules'"
                title="自定义校验"
                description="选择适用于当前实体的校验器，并为当前字段配置参数"
                :disabled="!canConfigureCustomValidation(selectedField)"
                disabled-reason="请先将节点绑定到实体字段"
              >
                <FormCustomValidatorEditor
                  :field="selectedField"
                  :entity-code="customValidationEntityCode(selectedField)"
                  :fields="crossFieldCandidateFields"
                  :allow-comparison="canConfigureSelectedNodeCrossField"
                  :allow-remote="crossFieldCandidateFields.some(field => field.id === selectedField?.id)"
                  :model-value="selectedValidationConfig.customValidators"
                  @update:model-value="updateValidationConfig('customValidators', $event)"
                />
              </SettingsSection>

              <SettingsSection
                :disabled="!canConfigureSelectedNodeUniqueness"
                disabled-reason="仅绑定实体字段且类型支持比较时可配置唯一性"
                v-show="activeNodeSettingsTab === 'rules'"
                title="唯一性"
                description="规则只属于当前表单；未配置该规则的其他表单不会触发前后端校验"
              >
                <template #summary>
                  <el-tag
                    size="small"
                    :type="selectedUniquenessConfig.mode === 'NONE' ? 'info' : 'success'"
                  >
                    {{ selectedUniquenessModeLabel }}
                  </el-tag>
                </template>

                <el-alert
                  type="info"
                  :closable="false"
                  show-icon
                  class="uniqueness-scope-tip"
                  title="按当前已发布表单配置生效"
                  description="其他表单未设置时不会发起预检，服务端提交也不会套用本表单规则。"
                />

                <el-form-item label="唯一模式">
                  <el-select
                    :model-value="selectedUniquenessConfig.mode"
                    style="width: 100%"
                    @update:model-value="updateSelectedUniqueness('mode', $event)"
                  >
                    <el-option label="不校验" value="NONE" />
                    <el-option label="当前字段全局唯一" value="GLOBAL" />
                    <el-option label="满足条件时唯一" value="CONDITIONAL" />
                  </el-select>
                </el-form-item>

                <template v-if="selectedUniquenessConfig.mode !== 'NONE'">
                  <el-form-item label="忽略空值">
                    <el-switch
                      :model-value="selectedUniquenessConfig.ignoreBlank"
                      @update:model-value="updateSelectedUniqueness('ignoreBlank', $event)"
                    />
                  </el-form-item>
                  <el-form-item label="错误提示">
                    <el-input
                      :model-value="selectedUniquenessConfig.message || ''"
                      maxlength="200"
                      placeholder="例如：项目名称在当前状态下已存在"
                      @update:model-value="updateSelectedUniqueness('message', $event)"
                    />
                  </el-form-item>

                  <div
                    v-if="selectedUniquenessConfig.mode === 'CONDITIONAL'"
                    class="uniqueness-condition-editor"
                  >
                    <div class="uniqueness-subtitle">唯一规则生效条件</div>
                    <div class="form-tip">
                      只有当前记录满足条件时才查重；参与比较的数据也必须满足同一条件。
                    </div>
                    <FlowConditionGroupEditor
                      :group="selectedUniquenessConditionRoot"
                      :entity-fields="uniqueConditionFields"
                      :include-approval-property="false"
                      :operator-options="uniqueConditionOperatorOptions"
                      @change="persistSelectedUniquenessCondition"
                    />
                  </div>

                  <div class="uniqueness-precheck-editor">
                    <div class="uniqueness-subtitle">提前重复检查</div>
                    <el-form-item label="启用预检">
                      <el-switch
                        :model-value="selectedUniquenessConfig.precheck.enabled"
                        @update:model-value="updateSelectedUniquenessPrecheck('enabled', $event)"
                      />
                    </el-form-item>
                    <template v-if="selectedUniquenessConfig.precheck.enabled">
                      <el-form-item label="触发时机">
                        <el-select
                          :model-value="selectedUniquenessConfig.precheck.trigger"
                          style="width: 100%"
                          @update:model-value="updateSelectedUniquenessPrecheck('trigger', $event)"
                        >
                          <el-option label="字段变化后" value="CHANGE" />
                          <el-option label="字段失焦后" value="BLUR" />
                          <el-option label="仅提交时" value="SUBMIT_ONLY" />
                        </el-select>
                      </el-form-item>
                      <el-form-item
                        v-if="selectedUniquenessConfig.precheck.trigger === 'CHANGE'"
                        label="防抖时间"
                      >
                        <el-input-number
                          :model-value="selectedUniquenessConfig.precheck.debounceMs"
                          :min="200"
                          :max="3000"
                          :step="100"
                          controls-position="right"
                          @update:model-value="updateSelectedUniquenessPrecheck('debounceMs', $event)"
                        />
                        <span class="uniqueness-unit">毫秒</span>
                      </el-form-item>
                      <el-form-item
                        v-if="selectedUniquenessConfig.mode === 'CONDITIONAL'
                          && selectedUniquenessConfig.precheck.trigger === 'CHANGE'"
                        label="监听条件字段"
                      >
                        <el-switch
                          :model-value="selectedUniquenessConfig.precheck.watchConditionFields"
                          @update:model-value="updateSelectedUniquenessPrecheck('watchConditionFields', $event)"
                        />
                      </el-form-item>
                    </template>
                  </div>
                </template>
              </SettingsSection>

              <SettingsSection
                v-show="activeNodeSettingsTab === 'rules'"
                title="附件项逻辑必填"
                description="条件满足时，指定附件项至少上传一份文件"
                :disabled="!selectedAttachmentItems.length"
                disabled-reason="仅配置了附件项的文件或图片字段支持此配置"
              >
                <FormNodeAttachmentConditions
                  :field="selectedField"
                  :fields="entityFields"
                  :attachment-items="selectedAttachmentItems"
                  :disabled="!selectedAttachmentItems.length"
                />
              </SettingsSection>

              <SettingsSection
                v-show="activeNodeSettingsTab === 'interaction'"
                title="值与计算"
                description="配置字段赋值、计算和选项联动"
                :disabled="!isFieldNode"
                disabled-reason="仅实体字段支持值与计算"
                :default-expanded="true"
                primary
              >
                <FormNodeValueLinkage
                  :field="selectedField"
                  :fields="entityFields"
                  :inherits-options-interface="nodeInheritsOptionsInterface(selectedField)"
                  :disabled="!isFieldNode"
                />
              </SettingsSection>

              <SettingsSection
                v-show="activeNodeSettingsTab === 'interaction'"
                title="事件与回填"
                :disabled="!isFieldNode"
                disabled-reason="仅实体字段支持事件与回填"
                :default-expanded="true"
              >
                <FormNodeEventBindings
                  :form-id="form.id || ''"
                  :field="selectedField"
                  :form-fields="formFields"
                  :field-options="eventFieldOptions"
                  :enabled="isFieldNode"
                  @changed="loadDiff"
                />
              </SettingsSection>

              <SettingsSection
                v-show="activeNodeSettingsTab === 'interaction'"
                title="前端脚本事件"
                description="处理浏览器中的字段交互，随当前节点保存、发布后生效"
                :disabled="!isFieldNode"
                disabled-reason="仅实体字段支持前端脚本事件"
              >
                <template #summary>
                  <el-tag :type="hasEventConfig ? 'success' : 'info'" size="small">
                    {{ hasEventConfig ? '已配置' : '未配置' }}
                  </el-tag>
                </template>
                <div class="field-script-overview">
                  <el-button plain :disabled="!isFieldNode" @click="openEventConfig">配置前端脚本</el-button>
                  <div v-if="configuredScriptEvents.length" class="field-script-overview__events" aria-label="已配置的前端事件">
                    <el-tag v-for="event in configuredScriptEvents" :key="event.name" effect="plain">
                      {{ event.label }}
                    </el-tag>
                  </div>
                  <span v-else class="field-script-overview__empty">暂未配置事件</span>
                </div>
              </SettingsSection>

              <FormNodeDataSettings />
            </el-form>
          </el-scrollbar>
        </template>
        
        <div v-else class="empty-property">
          <el-empty description="点击字段进行配置">
            <template #image>
              <el-icon :size="48" color="#dcdfe6"><Edit /></el-icon>
            </template>
          </el-empty>
        </div>
        <template #footer>
          <div v-if="selectedField || selectedRelatedContent" class="node-property-actions">
            <span>只保存当前属性，其他未保存修改继续保留。</span>
            <el-button
              type="primary"
              :loading="savingNode"
              :disabled="gridResizeInProgress"
              @click="selectedRelatedContent ? saveSelectedRelatedContent() : saveSelectedNode()"
            >
              <el-icon><Check /></el-icon>保存当前属性
            </el-button>
          </div>
        </template>
      </el-drawer>

    <el-dialog
      v-model="componentConfigVisible"
      :title="selectedComponentConfigTitle"
      width="min(860px, calc(100vw - 32px))"
      append-to-body
      destroy-on-close
      :close-on-click-modal="false"
    >
      <div v-if="componentConfigVisible && componentConfigDraft" class="component-configuration">
        <ConfigSchemaEditor
          v-if="selectedComponentSchema.length"
          ref="componentSchemaEditor"
          v-model="selectedComponentConfig"
          :schema="selectedComponentSchema"
          :common-group-title="isSelectedDataPicker ? '面板设置' : '组件参数'"
        >
          <template v-if="draftCascaderUsesInterface" #common-fields>
            <FormNodeDataSourceBindingEditor
              :extension-id="draftCascaderBinding.extensionId"
              :input-mapping-text="draftCascaderBinding.inputMappingText"
              :output-mapping-text="draftCascaderBinding.outputMappingText"
              :interfaces="interfacesByUsage.FIELD_OPTIONS || []"
              :help="cascaderInterfaceHelp"
              label="级联数据接口"
              cascader
              :cascader-node-fields="selectedComponentConfig.cascaderNodeFields"
              :cascader-load-mode="selectedComponentConfig.cascaderLoadMode"
              @update:extension-id="updateCascaderBinding('extensionId', $event)"
              @update:input-mapping-text="updateCascaderBinding('inputMappingText', $event)"
              @update:output-mapping-text="updateCascaderBinding('outputMappingText', $event)"
              @update:cascader-node-field="updateCascaderNodeField"
            />
          </template>
        </ConfigSchemaEditor>
        <el-form v-if="isSelectedDataPicker" label-width="110px" size="small" @submit.prevent>
          <DataPickerSettings
            :field="componentConfigDraft"
            :form-id="form.id"
            :fields="componentConfigSourceFields"
            :interfaces="interfacesByUsage"
            :source-fields="componentConfigSourceFields"
            :source-entity-fields="componentConfigEntityFields"
          />
        </el-form>
        <FormNodeReferenceSettings
          v-if="isReferenceFieldNode"
          :field="componentConfigDraft"
          :settings="referenceListSettings"
          :form-id="form.id"
        />
      </div>
      <el-alert v-if="componentConfigError" class="component-config-error" :title="componentConfigError" type="error" :closable="false" show-icon />
      <template #footer>
        <el-button @click="componentConfigVisible = false">取消</el-button>
        <el-button type="primary" @click="confirmComponentConfig">确定</el-button>
      </template>
    </el-dialog>

    <FormDesignerSettingsDrawer
      v-model="showFormSettings"
      v-model:active-tab="activeFormSettingsTab"
      :related-content-count="relatedContentCount"
    >
      <template #related-content>
        <RelatedContentPanel
          ref="relatedContentPanelRef"
          embedded draft-mode
          :items="relatedContents"
          @edit-draft="openRelatedContent"
          @create-same-record-draft="createSameRecordContentDraft"
          @delete-draft="deleteRelatedContentDraft"
          @refresh-drafts="refreshRelatedContentDrafts"
          owner-type="FORM"
          :owner-id="form.id || ''"
          :source-entity="entityInfo"
          :source-fields="entityFields"
          :source-content-fields="formFields"
          :anchor-options="relatedContentAnchorOptions"
          @count-change="relatedContentCount = $event"
          @loaded="relatedContents = $event"
          @changed="handleRelatedContentChanged"
        />
      </template>
    </FormDesignerSettingsDrawer>

    <el-dialog v-model="showPreview" title="表单预览" width="900px" destroy-on-close>
      <div class="preview-mode-toolbar">
        <span>预览模式</span>
        <el-segmented
          v-model="previewMode"
          :options="previewModeOptions"
        />
      </div>
      <div class="preview-container">
        <FormPreviewLinkage
          :key="previewMode"
          :form="previewForm"
          design-preview
          :mode="previewMode"
          :readonly="previewMode === 'view' || isSystemEntity"
          :entity-code="entityInfo.entityCode || ''"
          :entity-definition="entityInfo"
          :entity-fields="entityFields"
          :data-source-runtime="previewDataSourceRuntime"
          :form-actions="previewActions"
          @form-action="handlePreviewAction"
        />
      </div>
      <template #footer>
        <FormActionBar
          :actions="previewFooterActions"
          @action="handlePreviewAction"
        />
      </template>
    </el-dialog>
    
    <EventConfigPanel
      v-model:visible="showEventConfig"
      :model-value="currentEventValues"
      :field="currentEventField"
      @save="handleSaveEvent"
    />

    <el-dialog v-model="showFormExtensionConfig" title="自定义表单组件参数" width="640px">
      <ConfigSchemaEditor
        v-model="viewConfig.customComponentProps"
        :schema="selectedCustomFormSchema"
      />
      <template #footer>
        <el-button type="primary" @click="showFormExtensionConfig = false">关闭扩展设置</el-button>
      </template>
    </el-dialog>

    <UiConfigPublishDialog
      v-model="publishDialogVisible"
      config-type="FORM"
      :config-id="form.id || ''"
      config-label="表单"
      @published="handlePublished"
    />

    <EventBindingDialog
      ref="eventBindingDialogRef"
      owner-type="FORM"
      :owner-id="form.id || ''"
      owner-label="表单"
      :field-options="eventFieldOptions"
      @changed="loadDiff"
    />
    <RuntimeCodeViewerDialog ref="runtimeCodeDialogRef" />

  </div>
</template>

<script setup>
import { showRequestError } from '@/shared/request'

import { compatibleFormComponentOptions, createFormNodeEditorModel, getEditableNodeDataSourceUsages } from './form-designer/formNodeEditorModel.js'

import { resolveFormLabelPosition, resolveFormLabelWidth, resolveNewFormFieldGridSpan } from '@/shared/form-layout'

import { ref, computed, watch, onMounted, provide, nextTick } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useBreadcrumbParents } from '@/composables/useBreadcrumbParents'
import { ElMessage, ElMessageBox } from 'element-plus'
import { Check, View, Search, Document, Edit, DocumentAdd, Plus, Rank, Setting, CircleCheck, CircleClose } from '@element-plus/icons-vue'
import FormNodeDesignItem from '@/components/FormNodeDesignItem.vue'
import FormNodeDraggableList from '@/components/FormNodeDraggableList.vue'
import FormPreviewLinkage from '@/components/FormPreviewLinkage.vue'
import { getEntityStatusList } from '@/api/entityStatus'
import { ENTITY_STATUS_OPTIONS_EXTENSION_ID, getEffectiveEntityStatusOptions, isSystemEntityStatusField } from '@flow/workflow-core/entity-status-runtime'
import { createFormDataSourceRuntime, getFormDataSourceBindings } from '@flow/workflow-core/form-runtime'
import FormActionBar from '@/components/FormActionBar.vue'
import FormNodeValueLinkage from '@/components/form-designer/FormNodeValueLinkage.vue'
import FormNodeDefaultValue from '@/components/form-designer/FormNodeDefaultValue.vue'
import { formContextSample } from '@/shared/form-context-parameters'
import FormNodeDataSourceBindingEditor from '@/components/form-designer/FormNodeDataSourceBindingEditor.vue'
import { getFormDataSourceInterfaceHelp } from '@/shared/config-field-help'
import FormNodeAttachmentConditions from '@/components/form-designer/FormNodeAttachmentConditions.vue'
import { getFieldLinkageDraftError } from '@/composables/useFieldValueLinkage'
import { getAttachmentConditionError } from '@/shared/form-field-linkage'
import { getFieldDefaultError } from '@/shared/form-field-default'
import EventConfigPanel from '@/components/EventConfigPanel.vue'
import { readFieldScripts, writeFieldScripts } from '@flow/workflow-core/browser/field-event-scripts'
import { getFieldScriptEventCatalog, validateFieldScriptConfiguration } from '@/shared/field-script-configuration'
import EventBindingDialog from '@/components/ui-config/EventBindingDialog.vue'
import FormNodeEventBindings from '@/components/form-designer/FormNodeEventBindings.vue'
import ConfigSchemaEditor from '@/components/ConfigSchemaEditor.vue'
import { getMissingComponentConfig } from '@/shared/component-config'
import ConfigHelpLabel from '@/components/ConfigHelpLabel.vue'
import SettingsSection from '@/components/SettingsSection.vue'
import SettingsCapability from '@/components/SettingsCapability.vue'
import SettingsFormItem from '@/components/SettingsFormItem.vue'
import FlowConditionGroupEditor from '@/components/FlowConditionGroupEditor.vue'
import UiConfigPublishDialog from '@/components/UiConfigPublishDialog.vue'
import FormDesignerSettingsDrawer from '@/components/form-designer/FormDesignerSettingsDrawer.vue'
import FormCustomRendererWorkspace from '@/components/form-designer/FormCustomRendererWorkspace.vue'
import FormNodeDataSettings from '@/components/form-designer/FormNodeDataSettings.vue'
import FormNodeReferenceSettings from '@/components/form-designer/FormNodeReferenceSettings.vue'
import DataPickerSettings from '@/components/form-designer/DataPickerSettings.vue'
import FormCustomValidatorEditor from '@/components/FormCustomValidatorEditor.vue'
import { validateCustomValidationConfig } from '@flow/workflow-core/form-custom-validation'
import FormNodeStateConditions from '@/components/form-designer/FormNodeStateConditions.vue'
import { getFieldStateConditionError } from '@/shared/form-field-state-conditions'
import { getCrossFieldConfig, supportsCrossFieldValidation, validateCrossFieldConfiguration } from '@flow/workflow-core/form-cross-field-validation'
import RuntimeCodeViewerDialog from '@/components/RuntimeCodeViewerDialog.vue'
import RelatedContentPanel from '@/components/related-content/RelatedContentPanel.vue'
import { uiCompositionApi } from '@/api/uiComposition'
import { createEmptyRelatedContent, validateRelatedContent, normalizeRelatedContent } from '@/shared/related-content'
import FormRelationPicker from '@/components/form-designer/FormRelationPicker.vue'
import { formRelatedContentsAt } from '@/shared/form-related-content'
import { buildRelationEditor } from '@/shared/relation-content'
import RelationContentDesignPreview from '@/components/form-designer/RelationContentDesignPreview.vue'
import RelatedContentConfigDialog from '@/components/related-content/RelatedContentConfigDialog.vue'
import { createRelatedContentDraftState, persistRelatedContentDraft, relatedContentIdentity } from './form-designer/relatedContentDraftModel'
import { FORM_DESIGNER_CONTEXT_KEY } from '@/components/form-designer/context'
import { useUnsavedChangesGuard } from '@/composables/useUnsavedChangesGuard'
import {
  getFormFieldComponentDescriptor,
  getFormFieldComponentOptions,
  hasFormFieldComponent
} from '@/extensions/core/registries/formFieldRegistry.js'
import {
  getCustomFormComponentOptions,
  getCustomFormDescriptor,
  hasCustomFormComponent
} from '@/extensions/core/registries/customComponentRegistry.js'
import {
  FORM_RENDERER_MODE_CUSTOM,
  FORM_RENDERER_MODE_DEFAULT,
  resolveFormRendererMode,
  shouldPersistFormNodes
} from '@/shared/form-renderer-mode'
import {
  FORM_NODE_MAX_DEPTH,
  FORM_NODE_ORDER_STEP,
  canContainFormNode,
  canPlaceFormNodeAtRoot,
  formNodeTypeLabel,
  normalizeFormNodeType
} from '@flow/workflow-core/form-node-hierarchy'
import {
  buildFormNodeDropPlan,
  getFormNodeDepth as getSharedFormNodeDepth,
  getFormNodeSubtreeHeight,
  orderFormNodesParentFirst,
  validateFormNodeDrop
} from '@/shared/form-node-drag'
import { getFormFieldValidationCapabilities, getFormNodeDataSourceUsages, getFormNodePropertySchema, normalizeFormFieldValidation, resolveFormNodeBinding, resolveFormNodeLayoutSpan } from '@flow/workflow-core/form-node-property-schema'
import {
  resolveFormContainerAppearance,
  supportsFormContainerAppearance
} from '@flow/workflow-core/form-container-appearance'
import {
  normalizeFormFieldUniqueness,
  supportsFormFieldUniqueness,
  validateFormFieldUniqueness
} from '@flow/workflow-core/form-field-uniqueness'
import {
  createFlowConditionConfig,
  createFlowConditionGroup
} from '@flow/workflow-core/utils/flowConditionGroups'
import {
  getDefaultFormFieldComponentType as getDefaultComponentType
} from '@flow/workflow-core/extensions/core/fieldPolicy'
import { useReferenceListSettings } from './form-designer/useReferenceListSettings.js'

import {
  FORM_LABEL_OVERFLOW_KEY,
  getRuntimeRegexPatternError,
  resolveFormComponentSize,
  resolveFormLabelOverflow,
  resolveVarcharFieldLength,
  safeParseConfig,
  stringifyConfig
} from '@flow/workflow-core/config-runtime'
import { parseJsonConfig } from '@/utils/jsonConfig'
import {
  filterEntityFieldsByLifecycle,
  getEntityReferenceSelectionHint,
  isWorkflowReady
} from '@/shared/entity-design'
import { isParentEntityReferenceTarget, isPublishedSubListOption, isSubListTargetFieldWritable, normalizeSubListParameterContract } from '@/shared/sub-list'
import {
  FORM_ACTION_MODES,
  emptyFormActionBar,
  footerFormActions,
  normalizeFormActionBar,
  resolveLocalFormActions,
  validateFormActionConfiguration
} from '@flow/workflow-core/form-actions'
import {
  buildFormDraftRuntimeSnapshot,
  buildRuntimeCodeArtifact,
  selectRuntimeRelease
} from '@/shared/runtime-code-generator'
import { entityApi } from '@/api/entity'
import { entityListConfigApi } from '@/api/entityListConfig'
import { entityListRuntimeApi } from '@/api/entityListRuntime'
import { isDictionaryPicker, isEntityListPicker, normalizePickerSchema, pickerSchemaSource, pickerWriteMode,
  supportsDictionaryPicker } from '@flow/workflow-core/data-picker'
import {
  getFormById,
  createForm,
  getEntityFields,
  getFormFields,
  patchFormMetadata,
  getFormNodes,
  createFormNode,
  patchFormNode,
  deleteFormNode,
  reorderFormNode,
  replaceFormNodes,
  getFormDiff,
  getFormRuntimeRelease
} from '@/api/entityForm'
import {
  uiConfigDraftApi,
  uiExtensionApi,
  uiEventBindingApi
} from '@/api/uiConfig'
import {
  normalizeInterfaceExtensions,
  resolveInterfaceExtensionId
} from '@/components/ui-config/interfaceExtensionModel'
import {
  buildUiConfigDraftDiscardRequest,
  canDiscardUiConfigDraft,
  isUiConfigDraftDiscardConflict,
  resolveUiConfigDraftStatus
} from '@/shared/ui-config-draft'

const route = useRoute()
const router = useRouter()
const formId = route.params.id
const entityId = route.query.entityId || ''

const isEdit = ref(!!formId)
const initializing = ref(true)
const saving = ref(false)
const savingNode = ref(false)
const reorderingNode = ref(false)
// 拖拽预览只影响画布排版；松手时才写入节点草稿，取消时直接清掉这个占位。
const gridSpanPreview = ref(null)
const savingGridSpan = ref(false)
const gridResizeInProgress = computed(() => Boolean(gridSpanPreview.value) || savingGridSpan.value)
const canvasNodeDragDisabled = computed(() => reorderingNode.value || gridResizeInProgress.value)
const nodeBaselines = ref(new Map())
const formBaseline = ref('')
// 只在服务端确认 actionBar 已持久化后递增，供按钮面板解锁事件配置。
const formActionPersistenceRevision = ref(0)
const persistedFormButtonKeys = ref([])
const showPreview = ref(false)
const showFormSettings = ref(false)
const activeFormSettingsTab = ref('basic')
const formRendererMode = ref(FORM_RENDERER_MODE_DEFAULT)
const previewMode = ref('create')
const propertyDrawerVisible = ref(false)
const showEventConfig = ref(false)
const showFormExtensionConfig = ref(false)
const eventBindingDialogRef = ref(null)
const releaseHistoryDialogRef = ref(null)
const runtimeCodeDialogRef = ref(null)
const relatedContentPanelRef = ref(null)
const relatedContentCount = ref(0)
const relatedContents = ref([])
const relatedDraftState = createRelatedContentDraftState()
const selectedRelatedKey = ref('')
const selectedRelatedContent = computed(() => relatedContents.value.find(item => relatedContentIdentity(item) === selectedRelatedKey.value) || null)
const selectedPropertyTitle = computed(() => selectedRelatedContent.value
  ? `${selectedRelatedContent.value.config.presentation.title || selectedRelatedContent.value.config.name || '关联内容'}属性`
  : selectedNodeTitle.value)
const selectedPropertyDirty = computed(() => selectedRelatedContent.value ? relatedDraftState.dirty(selectedRelatedContent.value) : selectedNodeDirty.value)
const inlineRelationContents = computed(() => formRelatedContentsAt(relatedContents.value, null, { preview: true }))
const runtimeCodeLoading = ref(false)
const currentEventField = ref(null)
const activeNodeSettingsTab = ref('basic')
const publishDialogVisible = ref(false)
const diffInfo = ref({ changed: true, changedSections: [] })
const diffLoadSucceeded = ref(false)
const discardDraftLoading = ref(false)
const gridResizeDisabled = computed(() => initializing.value || saving.value || savingNode.value
  || reorderingNode.value || discardDraftLoading.value || publishDialogVisible.value || savingGridSpan.value)
const interfaceExtensions = ref([])
const interfacesByUsage = ref({})
const extensionDefinitions = ref([])
const formNodes = ref([])
const isCustomRendererMode = computed(() =>
  formRendererMode.value === FORM_RENDERER_MODE_CUSTOM
)
const designChildrenMap = computed(() => {
  const result = new Map()
  formFields.value.forEach(node => {
    const parentId = node.parentId || ''
    if (!result.has(parentId)) result.set(parentId, [])
    result.get(parentId).push(node)
  })
  result.forEach(nodes => nodes.sort((left, right) =>
    Number(left.orderKey || left.sortOrder || 0)
      - Number(right.orderKey || right.sortOrder || 0)
  ))
  return result
})
const rootDesignNodes = computed(() => designChildrenFor(''))
const relatedContentAnchorOptions = computed(() => formFields.value
  .filter(node => node?.id || node?.nodeKey)
  .map(node => ({
    value: String(node.id || node.nodeKey),
    label: `${nodeLabel(node)}（${formNodeTypeLabel(node.nodeType || legacyNodeType(node))}之后）`,
    nodeType: String(node.nodeType || legacyNodeType(node) || '').toUpperCase()
  })))
const formFieldComponentOptions = getFormFieldComponentOptions()
const localCustomFormOptions = getCustomFormComponentOptions()
const activeExtensionMap = computed(() => {
  const result = new Map()
  extensionDefinitions.value
    .filter(item => item.status === 'ACTIVE')
    .sort((left, right) => Number(right.version) - Number(left.version))
    .forEach(item => {
      const key = `${item.extensionType}:${item.extensionKey}`
      if (!result.has(key)) result.set(key, item)
    })
  return result
})
const customFormOptions = computed(() =>
  localCustomFormOptions.map(option => {
    const definition = activeExtensionMap.value.get(`FORM:${option.value}`)
    return {
      ...option,
      version: definition?.version || option.version || 1,
      snapshotVersion:
        definition?.snapshotVersion || option.snapshotVersion || 1,
      manifestRegistered: Boolean(definition)
    }
  })
)
const selectedCustomFormCatalogOption = computed(() => {
  const option = customFormOptions.value.find(item =>
    item.value === form.value.customComponent)
  return option
    ? {
        key: option.value,
        displayName: option.label,
        description: option.description
      }
    : null
})
const modeOptions = [
  { value: 'create', label: '新增' },
  { value: 'edit', label: '编辑' },
  { value: 'approve', label: '审批' },
  { value: 'view', label: '查看', editable: false }
]
const uniqueConditionOperatorOptions = [
  { label: '等于 (==)', value: '==' },
  { label: '不等于 (!=)', value: '!=' },
  { label: '大于 (>)', value: '>' },
  { label: '小于 (<)', value: '<' },
  { label: '大于等于 (>=)', value: '>=' },
  { label: '小于等于 (<=)', value: '<=' },
  { label: '包含', value: 'contains' },
  { label: '为空', value: 'empty' },
  { label: '不为空', value: 'notEmpty' }
]
const nodeTypeOptions = [
  { value: 'SECTION', label: '区块' },
  { value: 'GRID', label: '栅格' },
  { value: 'TAB_SET', label: 'Tab 集合' },
  { value: 'TAB', label: 'Tab 页' },
  { value: 'COLLAPSE', label: '折叠面板' },
  { value: 'TEXT', label: '说明文本' },
  { value: 'FIELD', label: '实体字段' },
  { value: 'SUB_FORM', label: '子表单' },
  { value: 'REPEATER', label: '明细表' },
  { value: 'ACTION_SLOT', label: '动作插槽' }
]
const ROOT_PARENT_VALUE = '__FORM_ROOT__'
const formDataSourceUsages = [
  { value: 'FIELD_OPTIONS', label: '字段选项' },
  { value: 'FIELD_PICKER_SCHEMA', label: '选择器字段描述' },
  { value: 'FIELD_PICKER_QUERY', label: '选择器分页查询' },
  { value: 'FIELD_PICKER_RESOLVE', label: '选择器按键解析' },
  { value: 'FIELD_DEFAULT', label: '字段默认值' },
  { value: 'SUBFORM_ROWS', label: '子表行数据' },
  { value: 'AFTER_LOAD', label: '加载后处理' },
  { value: 'BEFORE_SUBMIT', label: '提交前处理' }
]
const viewConfig = ref({
  labelWidth: 120,
  customComponentProps: {},
  actionBar: emptyFormActionBar()
})

const entityInfo = ref({})
const isSystemEntity = computed(() => entityInfo.value?.storageMode === 'SYSTEM')
watch(isSystemEntity, value => {
  if (!value) return
  formRendererMode.value = FORM_RENDERER_MODE_DEFAULT
  previewMode.value = 'view'
  const actionBar = normalizeFormActionBar(viewConfig.value.actionBar)
  viewConfig.value.actionBar = {
    version: 1,
    builtInOverrides: actionBar.builtInOverrides.close
      ? { close: actionBar.builtInOverrides.close }
      : {},
    customButtons: []
  }
})
const entityFields = ref([])
const {
  parseDocument,
  isSubFormField,
  isSubListField,
  legacyNodeType,
  nodeToField,
  fieldToNodePayload,
  restoreFieldConfig,
  entityFieldForFormField,
  isEntityFieldFixedRequired,
  attachmentItemsForField,
  cloneAttachmentItems
} = createFormNodeEditorModel({ entityFields, activeExtensionMap })
const formFields = ref([])
const selectedField = ref(null)
const regexTestVisible = ref(false)
const regexTestValue = ref('')
const regexTestTouched = ref(false)
watch(() => selectedField.value?.id, resetRegexTest)
const fieldSearch = ref('')
const entityNameById = ref({})
const entityCodeById = ref({})
const formListByEntity = ref([])
const childFormReleases = ref([])
const childFormReleaseLoading = ref(false)
const subListOptions = ref([])
const subListTargetFields = ref([])
const subListTargetFieldsLoading = ref(false)
let subListTargetFieldLoadSequence = 0
const eventFieldOptions = computed(() =>
  entityFields.value
    .filter(field => field.uiConfigurable !== false)
    .map(field => ({
      label: field.fieldName || field.fieldCode,
      value: field.fieldCode
    }))
)
const form = ref({
  id: formId,
  entityId: entityId,
  formName: '',
  formKey: '',
  layoutType: 'grid',
  status: 1,
  dataSourceBindingsDocument: null,
  customComponent: '',
  viewConfig: ''
})
useBreadcrumbParents(() => [{
  id: 'entity-form-list',
  menuName: '实体表单',
  // 接口加载后以表单归属为准，不依赖进入页面时是否携带 entityId 参数。
  path: form.value.entityId
    ? `/entity-form/list-by-entity/${encodeURIComponent(form.value.entityId)}`
    : ''
}])
const serverCanDiscardDraft = computed(() => canDiscardUiConfigDraft({
  diffLoadSucceeded: diffLoadSucceeded.value,
  diff: diffInfo.value,
  serverCanDiscardDraft: diffInfo.value.canDiscardDraft === true,
  activeReleaseId: form.value.activeReleaseId
}))
// 已发布基线存在时，尚未落库的关联新增/修改/删除也能撤销；纯本地撤销不调用发布回退接口。
const canDiscardDraft = computed(() => serverCanDiscardDraft.value
  || (diffLoadSucceeded.value && !!form.value.activeReleaseId && hasUnsavedLocalChanges()))
const draftStatus = computed(() => resolveUiConfigDraftStatus({
  diffLoadSucceeded: diffLoadSucceeded.value,
  diff: diffInfo.value
}))
// 工具栏使用短标签，悬停保留完整含义，避免将依赖变化误认为本地草稿修改。
const draftStatusLabel = computed(() => ({
  UNKNOWN: '状态未知',
  LOCAL_DRAFT: '待发布',
  DEPENDENCY_DRIFT: '依赖变更',
  IN_SYNC: '已同步'
})[draftStatus.value.key] || draftStatus.value.label)

const selectedCustomFormSchema = computed(() =>
  getCustomFormDescriptor(form.value.customComponent)?.configSchema || []
)
const selectedAttachmentItems = computed(() =>
  attachmentItemsForField(selectedField.value)
)
const selectedEntityFieldRequired = computed(() =>
  isEntityFieldFixedRequired(selectedField.value)
)
const customFormAvailable = computed(() =>
  Boolean(form.value.customComponent)
  && hasCustomFormComponent(form.value.customComponent)
)

const customFormButtonCount = computed(() =>
  viewConfig.value.actionBar?.customButtons?.filter(button =>
    button.enabled !== false
  ).length || 0
)

function refreshExtensionCatalog() {
  loadExtensionDefinitions()
}

function openFormSettings(tab = 'basic', behaviorTab = '') {
  // 兼容表单列表与自定义工作区的历史深链，直接定位到新的一级页签。
  const settingsTab = tab === 'data-events' ? (behaviorTab || 'events') : tab
  activeFormSettingsTab.value = settingsTab === 'data-source' ? 'events' : settingsTab
  showFormSettings.value = true
}

/** 所有关联入口定位同一草稿，只有默认页签不同，不能重读服务端覆盖输入。 */
async function openRelatedContent(item) {
  return openRelatedContentProperties(item, 'child-pages')
}

async function openRelatedContentProperties(item, tab = 'basic') {
  if (!item?.config) return
  selectedField.value = null
  selectedRelatedKey.value = relatedContentIdentity(item)
  activeNodeSettingsTab.value = availableNodeSettingsTabs.some(item => item.value === tab)
    ? tab : 'child-pages'
  showFormSettings.value = false
  propertyDrawerVisible.value = true
}

function createSameRecordContentDraft() {
  const item = createEmptyRelatedContent({ ownerType: 'FORM', sourceEntity: entityInfo.value, sameRecord: true })
  item.orderKey = Math.max(0, ...relatedContents.value.map(row => Number(row.orderKey) || 0)) + 1000000
  addRelatedContentDraft(item)
}

function addRelatedContentDraft(item) {
  const draft = normalizeRelatedContent(item, { ownerType: 'FORM', sourceEntity: entityInfo.value })
  relatedContents.value = [...relatedContents.value, draft]
  relatedContentCount.value = relatedContents.value.length
  openRelatedContentProperties(draft, 'child-pages')
}

function updateRelatedContentDraft(item) {
  if (relatedContentIdentity(item) !== selectedRelatedKey.value) return
  relatedContents.value = relatedContents.value.map(row => relatedContentIdentity(row) === selectedRelatedKey.value ? item : row)
}

function deleteRelatedContentDraft(item) {
  relatedDraftState.remove(item)
  relatedContents.value = relatedContents.value.filter(row => relatedContentIdentity(row) !== relatedContentIdentity(item))
  relatedContentCount.value = relatedContents.value.length
  if (selectedRelatedKey.value === relatedContentIdentity(item)) { selectedRelatedKey.value = ''; propertyDrawerVisible.value = false }
}

async function refreshRelatedContentDrafts() {
  if (relatedDraftState.hasChanges(relatedContents.value)) {
    ElMessage.info('当前关联属性有未保存修改，已保留草稿；保存后可刷新')
    return
  }
  await loadRelatedContents()
}

/** 节点型组成关系与普通关联使用同一子页面入口，仍按真实节点保存。 */
function openCompositionProperties(node) {
  openFieldProperties(node)
  activeNodeSettingsTab.value = 'child-pages'
}

/** 保存当前或全部关联草稿，修订号跟随每次成功写入；失败保留未完成项。 */
async function saveRelatedContentDrafts(onlyKey) {
  validateRelatedContentDrafts(onlyKey)
  await persistRelatedContentDraft({
    state: relatedDraftState, items: relatedContents.value, ownerId: form.value.id, api: uiCompositionApi,
    getOwnerRevision: () => form.value.revision,
    onRevision: revision => { if (Number.isInteger(Number(revision))) form.value.revision = Number(revision) },
    onSaved: item => { relatedContents.value = relatedContents.value.map(row => relatedContentIdentity(row) === relatedContentIdentity(item) ? normalizeRelatedContent(item) : row) },
    onlyKey
  })
}

/** 先检查本地关联草稿，再执行整表写入，避免明显缺项造成部分保存。 */
function validateRelatedContentDrafts(onlyKey) {
  for (const item of relatedContents.value) {
    if (onlyKey && relatedContentIdentity(item) !== onlyKey) continue
    if (!relatedDraftState.dirty(item)) continue
    const validation = validateRelatedContent(item, 'FORM')
    if (!validation.valid) {
      openRelatedContent(item)
      throw new Error(validation.errors[0].message)
    }
  }

}

async function saveSelectedRelatedContent() {
  if (savingNode.value || saving.value || gridResizeInProgress.value) return
  savingNode.value = true
  try {
    await saveRelatedContentDrafts(selectedRelatedKey.value)
    await loadDiff()
    ElMessage.success('当前属性已保存，发布后生效')
  } catch (error) { showRequestError(error, error?.message || '保存属性失败，输入已保留') }
  finally { savingNode.value = false }
}

async function removeRelatedContent(item) {
  try { await ElMessageBox.confirm('从当前草稿删除此关联内容？发布后生效。', '删除关联内容', { type: 'warning' }) } catch { return }
  deleteRelatedContentDraft(item)
}

/** 设置抽屉按需挂载；未打开时也要加载关联配置，保证设计画布和快捷入口完整。 */
async function loadRelatedContents({ strict = false } = {}) {
  if (relatedDraftState.hasChanges(relatedContents.value)) return
  const ownerId = form.value.id
  if (!ownerId) {
    relatedContents.value = []
    relatedContentCount.value = 0
    return
  }
  try {
    const response = await uiCompositionApi.list('FORM', ownerId)
    if (ownerId !== form.value.id) return
    const rows = [response, response?.records, response?.data, response?.list].find(Array.isArray) || []
    relatedContents.value = rows
      .map(item => normalizeRelatedContent(item, { ownerType: 'FORM', sourceEntity: entityInfo.value }))
      .sort((left, right) => Number(left.orderKey || 0) - Number(right.orderKey || 0))
    relatedContentCount.value = relatedContents.value.length
    // 旧接口已从编辑模型清除，仍需标记原始服务端记录待保存，避免直接发布时残留旧能力。
    relatedDraftState.reset(relatedContents.value, { sourceItems: rows })
  } catch (error) {
    if (ownerId !== form.value.id) return
    relatedContents.value = []
    relatedContentCount.value = 0
    showRequestError(error, error?.message || '关联内容加载失败，请在表单设置中刷新')
    if (strict) throw error
  }
}

/** 快捷关系入口与高级关联内容共用草稿，重载后同步画布、发布状态和修订号。 */
async function handleRelationContentSaved(event) {
  await loadRelatedContents()
  await handleRelatedContentChanged(event)
}

async function handleRelatedContentChanged(event) {
  // 关联内容属于当前表单草稿；刷新差异后，发布与撤销入口才能立即反映最新状态。
  if (Number.isInteger(Number(event?.ownerRevision))) {
    form.value.revision = Number(event.ownerRevision)
  }
  await loadDiff()
}

/**
 * 消费列表页的数据配置深链，让两个入口落到同一个设置页和同一个编辑器。
 */
function openLinkedFormSettings() {
  if (String(route.query.settings || '') !== 'data-events') return
  const section = route.query.section === 'input-parameters' ? 'input-parameters' : 'events'
  const targetType = String(route.query.targetType || 'OWNER').toUpperCase()
  const targetKey = String(route.query.targetKey || '')
  if (section === 'events' && targetType === 'FIELD' && targetKey) {
    const field = formFields.value.find(item => String(item.fieldCode) === targetKey)
    if (field) {
      eventBindingDialogRef.value?.openField(field)
      return
    }
  }
  if (section === 'events' && targetType === 'BUTTON' && targetKey) {
    eventBindingDialogRef.value?.openButton({ key: targetKey, label: targetKey })
    return
  }
  openFormSettings('data-events', section)
}

function validateCustomRendererSelection() {
  if (!isCustomRendererMode.value) return true
  if (!form.value.customComponent) {
    ElMessage.warning('请选择自定义表单组件')
    return false
  }
  if (!customFormAvailable.value) {
    ElMessage.warning('当前前端未注册该自定义表单组件')
    return false
  }
  return true
}

function shouldSaveCurrentFormNodes() {
  return shouldPersistFormNodes(formRendererMode.value)
}

/** 渲染方式由表单管理的编辑面板维护，设计页只读取草稿中已锁定的配置。 */
function resetRendererModeFromForm() {
  formRendererMode.value = isSystemEntity.value
    ? FORM_RENDERER_MODE_DEFAULT
    : resolveFormRendererMode(form.value.customComponent)
}

function requireDefaultFormNodes() {
  if (!shouldSaveCurrentFormNodes()) {
    return true
  }
  if (formFields.value.length === 0) {
    ElMessage.warning('请至少添加一个字段')
    return false
  }
  return true
}

function validateRendererForSave() {
  if (!validateCustomRendererSelection()) {
    return false
  }
  return requireDefaultFormNodes()
}

function validateRendererForPublish() {
  if (isCustomRendererMode.value && !validateCustomRendererSelection()) {
    return false
  }
  return true
}

/**
 * 在独立标签页打开表单扩展管理，避免离开设计器时丢失尚未保存的本地修改。
 */
function openExtensionManagement() {
  const extensionManagementRoute = router.resolve({
    path: '/dev/extensions',
    query: { type: 'UI_FORM' }
  })
  window.open(extensionManagementRoute.href, '_blank', 'noopener,noreferrer')
}

async function loadExtensionDefinitions({ strict = false } = {}) {
  try {
    extensionDefinitions.value = await uiExtensionApi.list()
  } catch (error) {
    extensionDefinitions.value = []
    if (strict) throw error
  }
}

const selectedComponentDescriptor = computed(() =>
  getFormFieldComponentDescriptor(selectedField.value?.componentType, selectedField.value?.componentVersion)
)

const availableFormFieldComponentOptions = computed(() =>
  compatibleFormComponentOptions(selectedField.value, formFieldComponentOptions)
)
const formComponentOptionGroups = computed(() => [
  { label: '系统预置', options: availableFormFieldComponentOptions.value.filter(option => option.origin === 'PLATFORM') },
  { label: '项目自定义', options: availableFormFieldComponentOptions.value.filter(option => option.origin !== 'PLATFORM') }
].filter(group => group.options.length))

const selectedComponentSchema = computed(() =>
  selectedComponentDescriptor.value?.configSchema || []
)

// 与当前组件的参数 Schema 共用注册描述，切换组件时标题同步更新，兼容项目自定义组件。
const selectedComponentConfigTitle = computed(() =>
  `${selectedComponentDescriptor.value?.label || selectedField.value?.componentType || '组件'}配置`
)

const componentConfigVisible = ref(false)
const componentConfigDraft = ref(null)
const componentConfigError = ref('')
const componentSchemaEditor = ref(null)
let componentConfigOwner = null
const componentConfigDraftKeys = [
  'componentProps', 'dataSourceBindings', 'dataSourceUsage',
  'cascaderDataSourceDraft', 'pickerInputDrafts', 'pickerInputErrors',
  'refEntityType', 'refEntityId', 'refEntityCode', 'refListKey', 'refListParameterMappings'
]
const selectedComponentConfig = computed({
  get() {
    return safeParseConfig(componentConfigDraft.value?.componentProps)
  },
  set(value) {
    componentConfigDraft.value.componentProps = stringifyConfig(value)
  }
})
const draftCascaderUsesInterface = computed(() => cascaderUsesInterface(componentConfigDraft.value))
const draftCascaderBinding = computed(() => readCascaderBinding(componentConfigDraft.value))
const cascaderInterfaceHelp = getFormDataSourceInterfaceHelp('FIELD_OPTIONS', { cascader: true })
const canConfigureSelectedWordLimit = computed(() =>
  ['input', 'textarea'].includes(
    String(selectedField.value?.componentType || '').toLowerCase()
  )
)
const selectedWordLimitVisible = computed(() =>
  safeParseConfig(selectedField.value?.componentProps).showWordLimit !== false
)
const isSelectedDataPicker = computed(() => isDataPickerField(selectedField.value))
const selectedComponentConfigIssue = computed(() => {
  const field = selectedField.value
  const componentIssue = getCascaderBindingError(field) || getDataPickerSetupIssue(field)
  if (componentIssue) return componentIssue
  const missing = getMissingComponentConfig(selectedComponentSchema.value, safeParseConfig(field?.componentProps))
  return missing ? `请配置${missing.label || missing.key}` : ''
})
watch([selectedField, () => selectedField.value?.componentType, propertyDrawerVisible], () => {
  componentConfigVisible.value = false
})
watch(componentConfigVisible, visible => {
  if (!visible) {
    componentConfigDraft.value = null
    componentConfigOwner = null
  }
})

const selectedNodeType = computed(() =>
  String(selectedField.value?.nodeType || legacyNodeType(selectedField.value) || 'FIELD').toUpperCase()
)
const selectedNodePropertySchema = computed(() =>
  getFormNodePropertySchema(selectedNodeType.value)
)
const isEditableFieldNode = computed(() =>
  ['FIELD', 'SUB_FORM', 'REPEATER'].includes(selectedNodeType.value)
)
const isFieldNode = computed(() => selectedNodeType.value === 'FIELD')
const isTabNode = computed(() => selectedNodeType.value === 'TAB')
const canEditNodeLabel = computed(() =>
  ['SECTION', 'TAB', 'COLLAPSE', 'FIELD', 'SUB_FORM', 'REPEATER'].includes(
    selectedNodeType.value
  )
)
const canEditGridSpan = computed(() => canEditNodeGridSpan(selectedField.value))
const selectedNodeConfig = computed(() =>
  safeParseConfig(selectedField.value?.componentProps)
)
const canConfigureSelectedContainerAppearance = computed(() =>
  supportsFormContainerAppearance(selectedNodeType.value)
)
// 外观缺键时按节点类型回退到旧版视觉，避免打开历史表单后样式突变。
const selectedContainerAppearance = computed(() =>
  resolveFormContainerAppearance(
    selectedNodeType.value,
    selectedNodeConfig.value
  )
)
const isSectionTitleNode = computed(() =>
  selectedNodeType.value === 'TEXT'
    && String(selectedNodeConfig.value.textStyle || '').toUpperCase() === 'SECTION_TITLE'
)
const selectedNodeTypeLabel = computed(() => {
  if (isSectionTitleNode.value) return '节'
  return nodeTypeOptions.find(option => option.value === selectedNodeType.value)?.label
    || selectedNodeType.value
})
const selectedNodeTitle = computed(() => {
  const field = selectedField.value
  if (!field) return '节点属性'
  const label = field.fieldLabel || field.fieldName || selectedNodeTypeLabel.value
  const code = field.fieldCode || field.nodeKey
  return code ? `${label}（${code}）` : label
})
const availableNodeDataSourceUsages = computed(() => {
  const editable = getEditableNodeDataSourceUsages(selectedNodeType.value, selectedField.value?.dataSourceBindings)
  return formDataSourceUsages.filter(usage => editable.includes(usage.value))
})

const availableParentNodes = computed(() =>
  formFields.value
    .filter(field => isValidParentCandidate(field, selectedField.value))
    .map(field => ({
      id: field.id,
      label: formatParentOptionLabel(field)
    }))
)
const availableTabSetNodes = computed(() =>
  formFields.value
    .filter(field =>
      String(field.nodeType || legacyNodeType(field)).toUpperCase() === 'TAB_SET'
    )
    .map(field => ({
      id: field.id,
      label: field.fieldLabel || field.fieldName || field.fieldCode
    }))
)
const canMoveSelectedNodeToRoot = computed(() =>
  canPlaceFormNodeAtRoot(selectedNodeType.value)
    && getSubtreeHeight(selectedField.value?.id) <= FORM_NODE_MAX_DEPTH
)
const selectedParentValue = computed(() =>
  selectedField.value?.parentId || ROOT_PARENT_VALUE
)
const selectedParentHelp = computed(() => {
  if (isTabNode.value) {
    return 'Tab 页只能位于 Tab 集合下；候选项已排除非法类型、循环引用和超过 8 层的目标。'
  }
  if (selectedNodeType.value === 'TAB_SET') {
    return 'Tab 集合可放在根节点或普通容器内，但其直接子节点只能是 Tab 页。'
  }
  return '可放在根节点或兼容容器内；不能直接放入 Tab 集合，候选项已排除自身、后代和超过 8 层的目标。'
})

const selectedValidationConfig = computed(() =>
  safeParseConfig(selectedField.value?.validationRules)
)
const selectedUniquenessConfig = computed(() =>
  normalizeFormFieldUniqueness(
    selectedValidationConfig.value.uniqueness,
    selectedField.value?.fieldCode
      || selectedField.value?.bindingRef
      || selectedField.value?.nodeKey
  )
)
const selectedUniquenessConditionRoot = computed(() =>
  selectedUniquenessConfig.value.condition?.root || createFlowConditionGroup()
)
const selectedUniquenessModeLabel = computed(() => ({
  NONE: '未配置',
  GLOBAL: '全局唯一',
  CONDITIONAL: '条件唯一'
})[selectedUniquenessConfig.value.mode] || '未配置')
const uniqueConditionFields = computed(() => {
  const currentCode = selectedField.value?.fieldCode
    || selectedField.value?.bindingRef
    || selectedField.value?.nodeKey
  return entityFields.value.filter(field =>
    field.uiConfigurable !== false && field.fieldCode !== currentCode
  )
})
const selectedValidationMaxLength = computed(() => {
  const configuredMaxLength = selectedValidationConfig.value.maxLength
  if (configuredMaxLength !== undefined
      && configuredMaxLength !== null
      && configuredMaxLength !== '') {
    return configuredMaxLength
  }

  // 数据库列长度只用于面板初始展示，不能写入 validationRules 固化为表单规则。
  const entityField = entityFieldForFormField(selectedField.value)
  return resolveVarcharFieldLength(entityField)
    ?? resolveVarcharFieldLength(selectedField.value)
})
const selectedValidationCapabilities = computed(() =>
  getFormFieldValidationCapabilities(selectedField.value?.fieldType)
)
const hasSelectedValidationCapabilities = computed(() =>
  Object.values(selectedValidationCapabilities.value).some(Boolean)
)
const selectedValidationRuleCount = computed(() =>
  ['minLength', 'maxLength', 'min', 'max', 'format', 'pattern'].filter(key => {
    const value = selectedValidationConfig.value[key]
    return value !== undefined && value !== null && value !== ''
  }).length
)
const selectedPatternError = computed(() =>
  getRuntimeRegexPatternError(selectedValidationConfig.value.pattern)
)
const isRegexTestInputDisabled = computed(() =>
  !selectedValidationConfig.value.pattern || Boolean(selectedPatternError.value)
)
const regexTestResult = computed(() => {
  if (!regexTestTouched.value || isRegexTestInputDisabled.value) return null
  try {
    // 与表单运行时保持相同的 JavaScript 正则语义，避免设计器测试结果与实际校验不一致。
    const pattern = new RegExp(selectedValidationConfig.value.pattern)
    pattern.lastIndex = 0
    return pattern.test(String(regexTestValue.value ?? ''))
  } catch {
    return null
  }
})
const canConfigureSelectedNodeDataSource = computed(() =>
  availableNodeDataSourceUsages.value.length > 0
)
const canConfigureSelectedNodeValidation = computed(() =>
  selectedNodePropertySchema.value.rules
    && hasSelectedValidationCapabilities.value
)
const canConfigureSelectedNodeUniqueness = computed(() =>
  selectedNodePropertySchema.value.rules
    && supportsFormFieldUniqueness(selectedField.value)
)
// 只开放当前实体 FIELD；布局容器不影响作用域，子表容器内节点不进入候选列表。
const crossFieldCandidateFields = computed(() => formFields.value.filter(field => {
  if (nodeTypeOf(field) !== 'FIELD' || !entityFieldForFormField(field)) return false
  const visited = new Set()
  let parent = nodeById(field.parentId)
  while (parent && !visited.has(parent.id)) {
    if (['SUB_FORM', 'REPEATER'].includes(nodeTypeOf(parent))) return false
    visited.add(parent.id)
    parent = nodeById(parent.parentId)
  }
  return true
}).map(field => ({ ...field, fieldType: entityFieldForFormField(field).fieldType })))
const canConfigureSelectedNodeCrossField = computed(() => isFieldNode.value
  && crossFieldCandidateFields.value.some(field => field.id === selectedField.value?.id)
  && supportsCrossFieldValidation(selectedField.value?.fieldType))
const canConfigureSelectedNodeModeAccess = computed(() =>
  selectedNodePropertySchema.value.editable.includes('modeAccess')
)
const referenceListSettings = useReferenceListSettings({
  selectedField, fields: formFields, entityFields, nodeById, nodeTypeOf, rememberEntityOption, componentConfigDraft
})
const { sourceFields: componentConfigSourceFields, sourceEntityFields: componentConfigEntityFields } = referenceListSettings
const isReferenceFieldNode = referenceListSettings.isReference
const canConfigureSelectedComponent = computed(() => isEditableFieldNode.value
  && (selectedComponentSchema.value.length > 0 || isSelectedDataPicker.value || isReferenceFieldNode.value))
const canConfigureSelectedNodeRelations = computed(() =>
  selectedNodePropertySchema.value.childForm
    || isSubListField(selectedField.value)
    || isReferenceFieldNode.value
)
// 固定配置入口，能力差异在配置区内以禁用状态展示，切换节点时不跳换 Tab。
const availableNodeSettingsTabs = [
  { value: 'basic', label: '基础与布局' },
  { value: 'rules', label: '数据校验' },
  { value: 'interaction', label: '联动与事件' },
  { value: 'child-pages', label: '子页面' }
]
const selectedNodeDirty = computed(() => {
  const field = selectedField.value
  if (!field?.revision) return true
  return nodeBaselines.value.get(field.id) !== nodeFingerprint(field)
})
const selectedNodeDataSourceBindingCount = computed(() => {
  const field = selectedField.value
  if (!field) return 0
  const bindings = { ...parseDocument(field.dataSourceBindings) }
  const usage = String(field.dataSourceUsage || '').toUpperCase()
  if (usage) {
    if (field.interfaceExtensionId) {
      bindings[usage] = {
        ...(typeof bindings[usage] === 'object' ? bindings[usage] : {}),
        extensionId: field.interfaceExtensionId
      }
    } else {
      delete bindings[usage]
    }
  }
  return availableNodeDataSourceUsages.value.filter(usage => bindings[usage.value]).length
})
const selectedNodeDataSourceUsageLabel = computed(() =>
  availableNodeDataSourceUsages.value.find(
    item => item.value === selectedField.value?.dataSourceUsage
  )?.label || '当前用途'
)
const selectedNodeInterfaces = computed(() =>
  interfacesByUsage.value[selectedField.value?.dataSourceUsage] || []
)

// 草稿根属性和已保存的 componentProps.events 使用相同读取规则。
const currentEventValues = computed(() => readFieldScripts(currentEventField.value))
// 概览与编辑器共用读取规则，仅展示包含有效脚本的事件名称，不展示脚本内容。
const configuredScriptEvents = computed(() => {
  const labels = Object.fromEntries(getFieldScriptEventCatalog(selectedField.value).events.map(item => [item.name, item.label]))
  return Object.keys(readFieldScripts(selectedField.value)).map(name => ({ name, label: labels[name] ? `${labels[name]}（${name}）` : `${name}（待核对）` }))
})
const hasEventConfig = computed(() => configuredScriptEvents.value.length > 0)

provide(FORM_DESIGNER_CONTEXT_KEY, {
  form, isCustomRendererMode,
  viewConfig, isEdit, isSystemEntity,
  customFormButtonCount, entityInfo, entityFields, formFields, relatedContents,
  eventFieldOptions,
  formActionPersistenceRevision,
  persistedFormButtonKeys,
  gridResize: {
    canEdit: canEditNodeGridSpan, spanFor: getResizeHandleSpan, disabled: gridResizeDisabled,
    begin: beginGridResize, preview: previewGridResize, finish: finishGridResize
  },
  selectedCustomFormSchema, customFormOptions,
  selectedCustomFormCatalogOption, showFormExtensionConfig,
  onFormLifecycleSaved, onEventBindingsChanged: loadDiff,
  createActionSlotForButton,
  openExtensionManagement, refreshExtensionCatalog,
  selectedField, activeNodeSettingsTab, isFieldNode,
  canConfigureSelectedNodeDataSource,
  selectedNodeDataSourceBindingCount, availableNodeDataSourceUsages,
  isNodeDataSourceUsageConfigured, selectNodeDataSourceUsage,
  selectedNodeDataSourceUsageLabel, selectedNodeInterfaces,
  interfacesByUsage,
  clearSelectedNodeDataSourceBinding, canConfigureSelectedNodeRelations,
  isSubFormField, isSubListField, getEntityNameById, formListByEntity,
  handleChildFormChange, childFormReleases, childFormReleaseLoading,
  subListOptions, subListTargetFields, subListTargetFieldsLoading,
  handleSubListChange, getEntityReferenceSelectionHint
})

function boundEntityField(node) {
  if (node?.bindingType !== 'ENTITY_FIELD' || !node.bindingRef) return undefined
  return entityFields.value.find(item =>
    String(item.id) === String(node.bindingRef) || item.fieldCode === node.bindingRef)
}

const selectedSystemStatus = computed(() =>
  !isSystemEntity.value && isSystemEntityStatusField(boundEntityField(selectedField.value)))
const previewStatusOptions = ref([])
const statusOptionsExtension = computed(() => interfacesByUsage.value.FIELD_OPTIONS?.find(item =>
  item.extensionId === ENTITY_STATUS_OPTIONS_EXTENSION_ID))
const previewNeedsStatusMetadata = computed(() => !isSystemEntity.value
  && formFields.value.some(field => (!field.revision || !statusOptionsExtension.value)
    && isSystemEntityStatusField(boundEntityField(field))))

// 未保存的状态节点尚无可信草稿绑定，预览通过已有的实体元数据接口取选项。
watch([showPreview, () => entityInfo.value.entityCode, previewNeedsStatusMetadata],
async ([visible, code, needsMetadata], _, onCleanup) => {
  previewStatusOptions.value = []
  if (!visible || !code || !needsMetadata) return
  let current = true
  onCleanup(() => { current = false })
  try {
    const statuses = await getEntityStatusList(code)
    if (current) previewStatusOptions.value = getEffectiveEntityStatusOptions(statuses)
  } catch (error) {
    if (current) showRequestError(error, '加载实体状态失败')
  }
})

// 预览数据
const previewForm = computed(() => {
  const sortedFields = [...formFields.value].sort((a, b) => (a.sortOrder || 0) - (b.sortOrder || 0))
  const previewNodes = sortedFields.map((field, index) => {
    const node = fieldToNodeEntity({
      ...field,
      dataSourceBindings: { ...(field.dataSourceBindings || {}) },
      legacyProps: { ...(field.legacyProps || {}) },
    }, index)
    // 只补预览投影，不把继承绑定写回表单草稿；实际预览仍须由后端校验已保存节点。
    const source = boundEntityField(node)
    const systemStatus = !isSystemEntity.value && isSystemEntityStatusField(source)
    const extensionId = systemStatus
      ? (field.revision ? statusOptionsExtension.value?.extensionId : undefined)
      : source?.optionsInterfaceId
    if (extensionId || systemStatus) {
      const bindings = parseDocument(node.dataSourceBindingsDocument)
      if (extensionId) bindings.FIELD_OPTIONS = { extensionId }
      else delete bindings.FIELD_OPTIONS
      node.dataSourceBindingsDocument = stringifyConfig(bindings)
      if (systemStatus && !extensionId) node.runtimeOptions = previewStatusOptions.value
    }
    return node
  })
  return {
    ...form.value,
    viewConfig: viewConfig.value,
    fields: sortedFields,
    nodes: previewNodes,
    contextValues: formContextSample,
    viewCompositions: relatedContents.value
  }
})
const previewDataSourceRuntime = createFormDataSourceRuntime({
  getForm: () => previewForm.value,
  getMode: () => previewMode.value,
  executeDataSource: request => uiExtensionApi.preview(request.extensionId, {
    usage: request.bindingCode, configType: 'FORM', configId: request.ownerId,
    targetType: request.targetType, targetKey: request.targetKey, input: request.input
  })
})
const previewModeOptions = computed(() =>
  (isSystemEntity.value
    ? FORM_ACTION_MODES.filter(mode => mode.value === 'view')
    : FORM_ACTION_MODES
  ).map(mode => ({ label: mode.label, value: mode.value }))
)
const previewActions = computed(() =>
  resolveLocalFormActions(previewForm.value, {
    mode: previewMode.value,
    workflowReady: isWorkflowReady(entityInfo.value),
    hasProcessInstance: false,
    canApprove: true,
    systemEntity: isSystemEntity.value
  })
)
const previewFooterActions = computed(() =>
  footerFormActions(previewActions.value)
)

function handlePreviewAction(action) {
  ElMessage.info(`预览模式不执行“${action?.label || '按钮'}”`)
}

// 标签位置和宽度共用运行时解析规则，调整后画布立即反映表单设置。
const formLabelWidth = computed(() => resolveFormLabelWidth(form.value, viewConfig.value))
const formLabelPosition = computed(() => resolveFormLabelPosition(form.value, viewConfig.value))
const formComponentSize = computed(() => resolveFormComponentSize(viewConfig.value))
provide(FORM_LABEL_OVERFLOW_KEY, computed(() => resolveFormLabelOverflow(viewConfig.value)))

// 当前选中的是否为节
const isSelectedSection = computed(() => isSectionField(selectedField.value))

// 过滤后的字段
const filteredEntityFields = computed(() => {
  const configurableFields = entityFields.value.filter(
    field => field.uiConfigurable !== false && !['SUB_FORM', 'SUB_LIST'].includes(field.fieldType)
  )
  if (!fieldSearch.value) return configurableFields
  return configurableFields.filter(f =>
    f.fieldName.includes(fieldSearch.value) || 
    f.fieldCode.includes(fieldSearch.value)
  )
})

// 检查字段是否已在表单中
function isFieldInForm(entityField) {
  return formFields.value.some(f => f.fieldId === entityField.id)
}

function getNodeSpan(field, fallback = 24) {
  // 显式 GRID 容器中的子节点统一按 grid 规则计算，ACTION_SLOT 也能读取自己的宽度。
  if (gridSpanPreview.value?.field === field) return gridSpanPreview.value.span
  return resolveFormNodeLayoutSpan(field, 'grid', fallback)
}

function getNodeDesignStyle(field) {
  const span = gridSpanPreview.value?.field === field
    ? gridSpanPreview.value.span
    : resolveFormNodeLayoutSpan(field, form.value.layoutType, 24)
  const width = `${(span / 24) * 100}%`
  return {
    width,
    flex: `0 0 ${width}`
  }
}

/** 属性面板和画布共用同一能力判断，保留历史垂直和水平布局的固定宽度。 */
function canEditNodeGridSpan(field) {
  return Boolean(field && getFormNodePropertySchema(nodeTypeOf(field)).gridSpan
    && (form.value.layoutType === 'grid' || (field.parentId && nodeTypeOf(nodeById(field.parentId)) === 'GRID')))
}

function getResizeHandleSpan(field) {
  const parent = field.parentId ? nodeById(field.parentId) : null
  const fallback = nodeTypeOf(parent) === 'GRID'
    ? Number(parseDocument(parent.componentProps).defaultSpan || 12)
    : 24
  return getNodeSpan(field, fallback)
}

function beginGridResize(field) {
  if (gridResizeDisabled.value || gridSpanPreview.value || !canEditNodeGridSpan(field)) return false
  gridSpanPreview.value = { field, span: getResizeHandleSpan(field) }
  selectField(field)
  return true
}

function previewGridResize(field, span) {
  if (gridSpanPreview.value?.field === field) gridSpanPreview.value.span = span
}

/** 提交当前节点的最后一格宽度，span 为 null 时取消；新节点和失败的写入留待「保存全部」提交。 */
async function finishGridResize(field, span) {
  if (gridSpanPreview.value?.field !== field) return
  gridSpanPreview.value = null
  if (span == null || nodeById(field.id) !== field || span === getResizeHandleSpan(field)) return

  field.gridSpan = span
  const storedNode = formNodes.value.find(node => node.id === field.id)
  const fingerprint = nodeBaselines.value.get(field.id)
  if (!form.value.id || !field.revision || storedNode?.revision !== field.revision || !fingerprint) {
    ElMessage.info('栅格宽度已调整，点击「保存全部」写入草稿')
    return
  }

  savingGridSpan.value = true
  try {
    // 节点接口会替换整个 props 文档，因此用服务端版本合并宽度，保留其他本地编辑。
    const props = { ...parseDocument(storedNode.propsDocument), gridSpan: span }
    delete props.span // 历史跨度已由 gridSpan 接替，旧键不能随新属性提交。
    const saved = await patchFormNode(form.value.id, field.id, { expectedRevision: field.revision, props })
    rememberStoredFormNode(saved)
    field.revision = saved.revision
    const baseline = JSON.parse(fingerprint)
    baseline.props.gridSpan = span
    nodeBaselines.value.set(field.id, JSON.stringify(baseline))
    // 补读失败时仍保留已确认的节点修订号和基线，避免把已写入的宽度标为未保存。
    const latest = await getFormById(form.value.id).catch(() => null)
    if (latest) form.value.revision = latest.revision
    await loadDiff()
    if (latest) ElMessage.success('栅格宽度已保存到草稿，发布后生效')
    else ElMessage.warning('栅格宽度已保存，表单修订号刷新失败')
  } catch (error) {
    if (isRevisionConflict(error)) ElMessage.warning('配置已被其他人修改，当前宽度已保留，请刷新后重新确认')
    else showRequestError(error, error?.message || '保存栅格宽度失败，当前宽度已保留')
  } finally {
    savingGridSpan.value = false
  }
}

// 加载实体信息
async function loadEntityInfo({ strict = false } = {}) {
  const eid = entityId || form.value.entityId
  if (!eid) {
    if (strict) throw new Error('表单所属实体缺失')
    return
  }
  try {
    const data = await entityApi.getById(eid)
    entityInfo.value = data
    if (!isEdit.value) {
      form.value.formName = data.entityName + '表单'
      form.value.formKey = data.entityCode + '_form'
    }
  } catch (e) {
    console.error('加载实体信息失败:', e)
    if (strict) throw e
  }
}

// 根据实体ID获取实体名称
function getEntityNameById(id) {
  if (!id) return '-'
  return entityNameById.value[String(id)] || String(id)
}

function rememberEntityOption(entity) {
  if (!entity || Array.isArray(entity) || !entity.id) return
  entityNameById.value = {
    ...entityNameById.value,
    [String(entity.id)]: entity.entityName || entity.entityCode || String(entity.id)
  }
  entityCodeById.value = {
    ...entityCodeById.value,
    [String(entity.id)]: entity.entityCode || ''
  }
}

async function resolveReferencedEntityNames() {
  const ids = [...new Set(
    formFields.value
      .flatMap(field => [field.refEntityId, field.childEntityId])
      .map(value => String(value || ''))
      .filter(Boolean)
  )]
  if (!ids.length) return
  const options = await entityApi.resolveOptions({ ids }).catch(() => [])
  entityNameById.value = {
    ...entityNameById.value,
    ...Object.fromEntries(
      (options || []).map(item => [
        String(item.id),
        item.entityName || item.entityCode || String(item.id)
      ])
    )
  }
  entityCodeById.value = {
    ...entityCodeById.value,
    ...Object.fromEntries(
      (options || []).map(item => [
        String(item.id),
        item.entityCode || ''
      ])
    )
  }
}

// 加载指定实体的表单列表（排除当前正在编辑的表单）
async function loadFormListByEntity(targetEntityId) {
  if (!targetEntityId) {
    formListByEntity.value = []
    return
  }
  try {
    const res = await entityApi.getEntityForms(targetEntityId)
    // 兼容直接返回数组或 { data: [...] } 两种格式
    const list = Array.isArray(res) ? res : (Array.isArray(res.data) ? res.data : [])
    // 排除当前正在编辑的表单（避免循环引用）
    formListByEntity.value = list.filter(fm => String(fm.id) !== String(formId))
  } catch (e) {
    console.error('加载表单列表失败:', e)
    formListByEntity.value = []
  }
}

function normalizeReleaseList(response) {
  if (Array.isArray(response)) return response
  if (Array.isArray(response?.data)) return response.data
  if (Array.isArray(response?.records)) return response.records
  return []
}

async function fetchChildFormReleases(childFormId) {
  const formId = String(childFormId || '')
  if (!formId) return []
  const current = await getFormRuntimeRelease(formId)
  return current?.snapshotDocument ? [current] : []
}

async function loadChildFormReleases(
  childFormId,
  targetField = selectedField.value
) {
  if (!childFormId) { childFormReleases.value = []; return [] }
  childFormReleaseLoading.value = true
  try {
    const current = await fetchChildFormReleases(childFormId)
    if (targetField === selectedField.value) childFormReleases.value = current
    if (targetField) {
      targetField.childFormId = String(childFormId)
      targetField.refFormId = String(childFormId)
      delete targetField.childFormReleaseId
      delete targetField.childFormReleaseVersion
    }
    return current
  } finally { childFormReleaseLoading.value = false }
}

async function handleChildFormChange(childFormId) {
  const field = selectedField.value
  if (!field) return
  field.childFormId = childFormId || ''
  field.refFormId = childFormId || ''
  delete field.childFormReleaseId
  delete field.childFormReleaseVersion
  childFormReleases.value = []
  if (childFormId) {
    try { await loadChildFormReleases(childFormId, field) }
    catch (error) { ElMessage.warning(error?.message || '请先发布所选子表单') }
  }
}

async function loadSubListOptions(
  targetEntityId,
  targetField = selectedField.value,
  { propagateError = false } = {}
) {
  if (!targetEntityId) {
    subListOptions.value = []
    if (targetField === selectedField.value) {
      subListTargetFields.value = []
    }
    return []
  }
  try {
    const options = await entityApi.resolveOptions({
      ids: [String(targetEntityId)]
    }).catch(() => [])
    const entity = options?.[0]
    rememberEntityOption(entity)
    if (targetField) {
      targetField.refEntityCode =
        entity?.entityCode
        || entityCodeById.value[String(targetEntityId)]
        || targetField.refEntityCode
        || ''
    }
    const response = await entityListConfigApi.getByEntityId(targetEntityId)
    const lists = Array.isArray(response)
      ? response
      : response?.records || response?.list || response?.data || []
    const published = lists.filter(isPublishedSubListOption)
    if (targetField === selectedField.value) {
      subListOptions.value = published
    }
    return published
  } catch (error) {
    if (targetField === selectedField.value) {
      subListOptions.value = []
    }
    console.error('加载子列表配置失败:', error)
    // 交互式加载可降级为空选项；保存校验必须保留真实接口错误，不能误报为引用不存在。
    if (propagateError) throw error
    return []
  }
}

async function loadSubListTargetFields(
  targetEntityId,
  listRef,
  targetField = selectedField.value,
  { propagateError = false } = {}
) {
  const shouldUpdateUi =
    Boolean(targetField) && targetField === selectedField.value
  const sequence = shouldUpdateUi
    ? ++subListTargetFieldLoadSequence
    : subListTargetFieldLoadSequence
  if (shouldUpdateUi) {
    subListTargetFieldsLoading.value = true
  }
  const list = listRef && typeof listRef === 'object'
    ? listRef
    : { id: listRef }
  if (!targetEntityId || (!list.id && !list.listKey)) {
    if (shouldUpdateUi) {
      subListTargetFields.value = []
      subListTargetFieldsLoading.value = false
    }
    return []
  }
  try {
    const targetEntityCode =
      list.entityCode
      || targetField?.refEntityCode
      || entityCodeById.value[String(targetEntityId)]
      || ''
    const listConfigRequest =
      targetEntityCode && list.listKey
        ? entityListRuntimeApi.getSchema(
            targetEntityCode,
            list.listKey,
            'EMBEDDED'
          )
        : entityListConfigApi.getById(list.id)
    const [targetFieldsResponse, listConfig] = await Promise.all([
      getEntityFields(targetEntityId),
      listConfigRequest
    ])
    const targetFields = Array.isArray(targetFieldsResponse)
      ? targetFieldsResponse
      : targetFieldsResponse?.records
        || targetFieldsResponse?.list
        || targetFieldsResponse?.data
        || []
    const queryable = new Set(
      (listConfig?.fields || [])
        .filter(item => item.isQuery === true || item.isQuery === 1)
        .map(item => String(item.fieldCode || '').trim())
        .filter(Boolean)
    )
    const targetByCode = new Map(
      targetFields
        .filter(item => item.fieldCode)
        .map(item => [String(item.fieldCode), item])
    )
    ;(listConfig?.fields || []).forEach(item => {
      const code = String(item.fieldCode || '').trim()
      if (code && !targetByCode.has(code)) {
        targetByCode.set(code, item)
      }
    })
    const options = [...targetByCode.values()].map(item => ({
      ...item,
      fieldCode: String(item.fieldCode || '').trim(),
      fieldName: item.fieldName || item.fieldLabel || item.fieldCode,
      queryable: queryable.has(String(item.fieldCode || '').trim()),
      writable: isSubListTargetFieldWritable(item)
    }))
    if (shouldUpdateUi
        && sequence === subListTargetFieldLoadSequence) {
      subListTargetFields.value = options
    }
    return options
  } catch (error) {
    if (shouldUpdateUi
        && sequence === subListTargetFieldLoadSequence) {
      subListTargetFields.value = []
    }
    console.error('加载子列表目标字段失败:', error)
    // 保存校验依赖真实 schema；加载失败不能被折叠成“目标字段不存在”。
    if (propagateError) throw error
    return []
  } finally {
    if (shouldUpdateUi
        && sequence === subListTargetFieldLoadSequence) {
      subListTargetFieldsLoading.value = false
    }
  }
}

async function handleSubListChange(listKey) {
  const field = selectedField.value
  if (!field) return
  const selected = subListOptions.value.find(item =>
    item.listKey === listKey
  )
  field.refListKey = selected?.listKey || ''
  field.refListId = selected?.id || ''
  field.refListReleaseId = selected?.activeReleaseId || ''
  field.refListReleaseVersion = selected?.publishedVersion == null
    ? null
    : Number(selected.publishedVersion)
  await loadSubListTargetFields(
    field.refEntityId,
    selected,
    field
  )
}

async function ensureSubListBinding(field) {
  if (!isSubListField(field)) return
  const targetEntityId = field.refEntityId
  if (!targetEntityId) {
    throw new Error('子列表必须选择目标实体')
  }
  if (!field.refListKey) {
    throw new Error('子列表必须选择一个已发布列表')
  }
  const lists = await loadSubListOptions(targetEntityId, field, {
    propagateError: true
  })
  const selected = lists.find(item =>
    item.listKey === field.refListKey
  )
  if (!selected) {
    throw new Error('子列表引用的列表不存在、尚未发布或已失效')
  }
  field.refEntityCode =
    selected.entityCode
    || entityCodeById.value[String(targetEntityId)]
    || field.refEntityCode
    || ''
  if (!field.refEntityCode) {
    throw new Error('子列表目标实体编码解析失败')
  }
  field.refListId = selected.id || ''
  field.refListReleaseId = selected.activeReleaseId || ''
  field.refListReleaseVersion = selected.publishedVersion == null
    ? null
    : Number(selected.publishedVersion)

  const componentProps = safeParseConfig(field.componentProps)
  const contract = normalizeSubListParameterContract(
    componentProps.subListConfig?.parameterContract
  )
  if (contract.mappings.length === 0) return

  const targets = await loadSubListTargetFields(
    targetEntityId,
    selected,
    null,
    { propagateError: true }
  )
  const targetByCode = new Map(
    targets.map(item => [item.fieldCode, item])
  )
  const seenTargets = new Set()
  for (const mapping of contract.mappings) {
    if (seenTargets.has(mapping.targetField)) {
      throw new Error(
        `子列表参数“${mapping.targetFieldName || mapping.targetField}”重复配置`
      )
    }
    seenTargets.add(mapping.targetField)
    const target = targetByCode.get(mapping.targetField)
    if (!target) {
      throw new Error(
        `子列表参数目标字段不存在: ${mapping.targetField}`
      )
    }
    if (!target.queryable && !target.writable) {
      throw new Error(
        `目标字段“${target.fieldName}”未启用查询且不可新增，不能配置子列表参数`
      )
    }
    if (isParentEntityReferenceTarget(
      target,
      form.value.entityId || entityId
    ) && (
      mapping.source !== 'parent.recordId'
      || mapping.operator !== 'EQ'
      || mapping.required !== true
      || mapping.useForQuery !== true
    )) {
      throw new Error(
        `目标字段“${target.fieldName}”指向当前主实体，必须使用父记录ID并以“等于”方式参与查询`
      )
    }
    if (!mapping.useForQuery && !mapping.useForCreate) {
      throw new Error(
        `子列表参数“${mapping.targetFieldName || mapping.targetField}”至少选择查询或新增一种用途`
      )
    }
    if (mapping.useForQuery && !target.queryable) {
      throw new Error(
        `目标列表字段“${target.fieldName}”未启用查询，不能作为子列表参数过滤条件`
      )
    }
    if (mapping.useForCreate && !target.writable) {
      throw new Error(
        `目标实体字段“${target.fieldName}”不可写，不能作为新增初始值`
      )
    }
    const source = mapping.source
    if (typeof source === 'string' && !source.trim()) {
      throw new Error(
        `子列表参数“${mapping.targetFieldName || mapping.targetField}”未选择来源`
      )
    }
    if (typeof source === 'string' && source.startsWith('parent.data.')) {
      const parentFieldCode = source.slice('parent.data.'.length)
      if (!entityFields.value.some(item =>
        item.fieldCode === parentFieldCode)) {
        throw new Error(
          `子列表参数引用的父字段不存在: ${parentFieldCode}`
        )
      }
    }
  }
}

async function ensureChildFormReleaseBinding(field) {
  const childFormId = field.childFormId || field.refFormId
  if (!childFormId) return
  const current = await fetchChildFormReleases(childFormId)
  if (!current.length) throw new Error('所选子表单尚未发布')
  field.childFormId = String(childFormId)
  field.refFormId = String(childFormId)
  delete field.childFormReleaseId
  delete field.childFormReleaseVersion
    }

// 给表单字段补充实体编码与数据字典绑定；不拷贝历史内嵌候选。
function enrichFieldCodes() {
  if (entityFields.value.length === 0 || formFields.value.length === 0) return
  formFields.value.forEach(field => {
    if (isEntityFieldFixedRequired(field)) {
      field.isRequired = 1
    }
    if (!field.fieldCode && field.fieldId) {
      // 使用字符串比较，避免数字/字符串类型不匹配
      const fieldIdStr = String(field.fieldId)
      const entityField = entityFields.value.find(ef => String(ef.id) === fieldIdStr)
      if (entityField && entityField.fieldCode) {
        field.fieldCode = entityField.fieldCode
      }
    }
    const entityField = entityFields.value.find(ef => String(ef.id) === String(field.fieldId))
    if (entityField?.dictType) field.dictType = entityField.dictType
  })
}

// 加载实体字段
async function loadEntityFields({ strict = false } = {}) {
  const eid = entityId || form.value.entityId
  if (!eid) {
    if (strict) throw new Error('表单所属实体缺失')
    return
  }

  try {
    const detailedFields = Array.isArray(entityInfo.value?.fields)
      ? entityInfo.value.fields
      : []
    const loadedFields = detailedFields.length > 0
      ? detailedFields
      : await getEntityFields(eid)
    entityFields.value = filterEntityFieldsByLifecycle(
      entityInfo.value,
      loadedFields
    ).filter(field => field.uiConfigurable !== false)
    enrichFieldCodes()
  } catch (e) {
    console.error('加载实体字段失败:', e)
    if (strict) throw e
  }
}

// 加载表单信息
async function loadFormInfo({ strict = false } = {}) {
  if (!isEdit.value) {
    if (strict) throw new Error('当前表单尚未创建')
    return
  }
  
  try {
    const data = await getFormById(formId)
    form.value = { ...form.value, ...data, layoutType: data.layoutType || 'vertical' }
    const parsedViewConfig = safeParseConfig(data.viewConfig)
    viewConfig.value = {
      labelWidth: 120,
      customComponentProps: {},
      ...parsedViewConfig,
      actionBar: normalizeFormActionBar(parsedViewConfig.actionBar)
    }
    resetRendererModeFromForm()
    if (data.entityId && !entityId) {
      form.value.entityId = data.entityId
    }
    rememberFormBaseline()
    rememberPersistedFormButtonKeys()
    formActionPersistenceRevision.value += 1
    await loadDiff({ strict })
  } catch (e) {
    console.error('加载表单信息失败:', e)
    if (strict) throw e
  }
}

function isNodeDataSourceUsageConfigured(usage) {
  const field = selectedField.value
  if (!field) return false
  if (field.dataSourceUsage === usage) {
    return Boolean(field.interfaceExtensionId)
  }
  const binding = parseDocument(field.dataSourceBindings)[usage]
  return Boolean(binding?.extensionId || resolveInterfaceExtensionId(
    binding,
    interfacesByUsage.value[usage] || []
  ))
}

function syncNodeDataSourceBinding(field, { throwOnError = false } = {}) {
  if (!field) return true
  const usage = String(field.dataSourceUsage || '').trim().toUpperCase()
  if (!usage) return true
  try {
    const bindings = { ...parseDocument(field.dataSourceBindings) }
    if (!field.interfaceExtensionId) {
      delete bindings[usage]
    } else {
      const existing = bindings[usage]
      const {
        serviceId: ignoredServiceId,
        operationCode: ignoredOperationCode,
        ...cleanExisting
      } = existing && typeof existing === 'object' && !Array.isArray(existing)
        ? existing
        : {}
      bindings[usage] = {
        ...cleanExisting,
        extensionId: field.interfaceExtensionId,
        inputMapping: parseJsonConfig(field.dataSourceInputMappingText, {
          fieldName: `${field.fieldLabel || field.fieldCode || '当前节点'}数据源输入映射`
        }),
        outputMapping: parseJsonConfig(field.dataSourceOutputMappingText, {
          fieldName: `${field.fieldLabel || field.fieldCode || '当前节点'}数据源输出映射`
        })
      }
    }
    field.dataSourceBindings = bindings
    return true
  } catch (error) {
    if (throwOnError) throw error
    showRequestError(error, error.message || '数据源映射格式不正确')
    return false
  }
}

function loadNodeDataSourceUsage(field, usage) {
  if (!field) return
  const binding = parseDocument(field.dataSourceBindings)[usage]
  const normalized = binding && typeof binding === 'object'
    ? binding
    : {}
  field.dataSourceUsage = usage
  field.interfaceExtensionId = resolveInterfaceExtensionId(
    normalized,
    interfacesByUsage.value[usage] || []
  )
  field.dataSourceInputMappingText = stringifyConfig(
    normalized.inputMapping || {}
  )
  field.dataSourceOutputMappingText = stringifyConfig(
    normalized.outputMapping || {}
  )
}

function selectNodeDataSourceUsage(usage) {
  const field = selectedField.value
  if (!field || field.dataSourceUsage === usage
      || !availableNodeDataSourceUsages.value.some(item => item.value === usage)) return
  if (!syncNodeDataSourceBinding(field)) return
  loadNodeDataSourceUsage(field, usage)
}

function clearSelectedNodeDataSourceBinding() {
  const field = selectedField.value
  if (!field?.dataSourceUsage) return
  const bindings = { ...parseDocument(field.dataSourceBindings) }
  delete bindings[field.dataSourceUsage]
  field.dataSourceBindings = bindings
  // 清除普通字段的旧绑定后，自动定位剩余的旧绑定；子表仍可重新配置当前用途。
  const usages = getEditableNodeDataSourceUsages(nodeTypeOf(field), bindings)
  loadNodeDataSourceUsage(field, usages.includes(field.dataSourceUsage) ? field.dataSourceUsage : (usages[0] || ''))
}

/** 生命周期事件修改表单元数据，只接收新修订号和绑定，保留设计器内尚未保存的其他编辑。 */
async function onFormLifecycleSaved(updated) {
  if (String(updated?.id) !== String(form.value.id)) return
  form.value = {
    ...form.value,
    revision: updated.revision,
    dataSourceBindingsDocument: updated.dataSourceBindingsDocument
  }
  await loadDiff()
}

function nodeTypeOf(field) {
  return normalizeFormNodeType(field?.nodeType || legacyNodeType(field))
}

/**
 * 放置位置与画布标题共用节点显示名称；支持传入节点对象或节点 ID（画布组件按 ID 查询）。
 * Tab 页优先读取 componentProps 中的页签标题，与运行时标签规则（label/title/nodeKey）保持一致，
 * 否则页签在设计器里只显示默认的“Tab 页”或 ID，无法区分和切换。
 */
function nodeLabel(nodeOrId) {
  const node = nodeOrId && typeof nodeOrId === 'object'
    ? nodeOrId
    : nodeById(nodeOrId)
  if (!node) return typeof nodeOrId === 'string' ? nodeOrId : ''
  if (String(node.nodeType || legacyNodeType(node)).toUpperCase() === 'TAB') {
    const config = safeParseConfig(node.componentProps)
    if (config.label) return config.label
    if (config.title) return config.title
  }
  return node.fieldLabel || node.fieldName || node.fieldCode || node.nodeKey || node.id || ''
}

function nodeById(nodeId) {
  return formFields.value.find(item => String(item.id) === String(nodeId))
}

function getNodeDepth(nodeId) {
  return getSharedFormNodeDepth(formFields.value, nodeId)
}

function getSubtreeHeight(nodeId) {
  return getFormNodeSubtreeHeight(formFields.value, nodeId)
}

function isValidParentCandidate(parent, child) {
  if (!parent || !child) return false
  return validateFormNodeDrop(
    formFields.value,
    child,
    parent.id
  ).valid
}

function nodePathLabels(node) {
  const labels = []
  const visited = new Set()
  let current = node
  while (current) {
    const currentId = String(current.id)
    if (visited.has(currentId)) break
    visited.add(currentId)
    labels.unshift(
      current.fieldLabel || current.fieldName || current.fieldCode || currentId
    )
    current = current.parentId ? nodeById(current.parentId) : null
  }
  return labels
}

function formatParentOptionLabel(parent) {
  const path = nodePathLabels(parent)
  const parentLabel = path.pop()
  const location = path.length ? `（${path.join(' / ')} 下）` : ''
  return `${formNodeTypeLabel(nodeTypeOf(parent))} · ${parentLabel}${location}`
}

function nextNodePlacement(parentId, excludeId = '') {
  const siblings = designChildrenFor(parentId)
    .filter(item => String(item.id) !== String(excludeId))
  const maxOrderKey = siblings.reduce(
    (maximum, item) => Math.max(maximum, Number(item.orderKey || 0)),
    0
  )
  return {
    orderKey: maxOrderKey + FORM_NODE_ORDER_STEP,
    sortOrder: siblings.length
  }
}

function resolveDefaultParentId(nodeType) {
  const normalizedType = normalizeFormNodeType(nodeType)
  const selected = selectedField.value
  if (selected) {
    if (canContainFormNode(nodeTypeOf(selected), normalizedType)
        && getNodeDepth(selected.id) + 1 <= FORM_NODE_MAX_DEPTH) {
      return selected.id
    }
    const selectedParent = selected.parentId
      ? nodeById(selected.parentId)
      : null
    if (selectedParent
        && canContainFormNode(nodeTypeOf(selectedParent), normalizedType)
        && getNodeDepth(selectedParent.id) + 1 <= FORM_NODE_MAX_DEPTH) {
      return selectedParent.id
    }
    if (normalizedType === 'TAB') {
      let ancestor = selectedParent
      while (ancestor) {
        if (nodeTypeOf(ancestor) === 'TAB_SET') return ancestor.id
        ancestor = ancestor.parentId ? nodeById(ancestor.parentId) : null
      }
    }
  }
  if (normalizedType === 'TAB' && availableTabSetNodes.value.length === 1) {
    return availableTabSetNodes.value[0].id
  }
  return ''
}

function handleParentChange(value) {
  if (!selectedField.value) return
  const parentId = value === ROOT_PARENT_VALUE ? '' : value
  if (!parentId && !canPlaceFormNodeAtRoot(selectedNodeType.value)) {
    ElMessage.warning('Tab 页必须选择所属 Tab 集合')
    return
  }
  if (parentId) {
    const parent = nodeById(parentId)
    if (!isValidParentCandidate(parent, selectedField.value)) {
      ElMessage.warning('该父容器与当前节点不兼容，或移动后会形成循环/超过 8 层')
      return
    }
  }
  const placement = nextNodePlacement(parentId, selectedField.value.id)
  selectedField.value.parentId = parentId
  selectedField.value.orderKey = placement.orderKey
  selectedField.value.sortOrder = placement.sortOrder
  const targetLabel = parentId
    ? formatParentOptionLabel(nodeById(parentId))
    : '表单根节点'
  ElMessage.success(`已移动到${targetLabel}，保存草稿后写入服务器`)
}

function nodeFingerprint(field) {
  return JSON.stringify(fieldToNodePayload({
    ...field,
    componentProps: field.componentProps,
    validationRules: field.validationRules,
    extensionConfig: field.extensionConfig
  }))
}

function rememberNodeBaseline(field) {
  if (field?.id && field?.revision > 0) {
    nodeBaselines.value.set(field.id, nodeFingerprint(field))
  }
}

/** 缓存服务端确认的节点文档，供后续画布操作按修订号单独合并宽度。 */
function rememberStoredFormNode(node) {
  const index = formNodes.value.findIndex(item => item.id === node.id)
  if (index === -1) formNodes.value.push(node)
  else formNodes.value[index] = node
}

function formFingerprint() {
  return JSON.stringify({
    rendererMode: formRendererMode.value,
    formName: form.value.formName || '',
    description: form.value.description || '',
    layoutType: form.value.layoutType || 'vertical',
    isDefault: Boolean(form.value.isDefault),
    status: form.value.status,
    customComponent: form.value.customComponent || '',
    customComponentVersion: form.value.customComponentVersion || null,
    customComponentSnapshotVersion:
      form.value.customComponentSnapshotVersion || null,
    viewConfig: viewConfig.value
  })
}

function rememberFormBaseline() {
  formBaseline.value = formFingerprint()
}

/** 记录服务端已确认的按钮 key，避免未保存按钮先创建持久化事件绑定。 */
function rememberPersistedFormButtonKeys() {
  persistedFormButtonKeys.value = normalizeFormActionBar(
    viewConfig.value.actionBar
  ).customButtons.map(button => String(button.key || '').trim()).filter(Boolean)
}

function hasUnsavedLocalChanges() {
  if (formBaseline.value && formBaseline.value !== formFingerprint()) {
    return true
  }
  return hasUnsavedNodeChanges() || relatedDraftState.hasChanges(relatedContents.value)
}

function hasUnsavedNodeChanges() {
  return formFields.value.some(field =>
    !field.revision
      || nodeBaselines.value.get(field.id) !== nodeFingerprint(field)
  )
}

useUnsavedChangesGuard(() => hasUnsavedLocalChanges(), {
  message: '表单画布或属性有未保存修改，离开后这些修改将丢失。'
})

function fieldToNodeEntity(field, index) {
  const payload = fieldToNodePayload(field)
  return {
    id: payload.id,
    formId: form.value.id,
    parentId: payload.parentId,
    nodeKey: payload.nodeKey,
    nodeType: payload.nodeType,
    bindingType: payload.bindingType,
    bindingRef: payload.bindingRef,
    componentVersion: payload.componentVersion,
    snapshotVersion: payload.snapshotVersion,
    propsDocument: stringifyConfig(payload.props),
    rulesDocument: stringifyConfig(payload.rules),
    dataSourceBindingsDocument: stringifyConfig(payload.dataSourceBindings),
    legacyPropsDocument: stringifyConfig(payload.legacyProps),
    orderKey: payload.orderKey || (index + 1) * 1000000,
    revision: field.revision || 1,
  }
}

// 加载表单字段
async function loadFormFields({ strict = false } = {}) {
  if (!isEdit.value) {
    if (strict) throw new Error('当前表单尚未创建')
    return
  }

  try {
    const [fields, nodes] = await Promise.all([
      getFormFields(formId),
      getFormNodes(formId)
    ])
    formNodes.value = Array.isArray(nodes) ? nodes : []
    // 字段接口补充实体关系元数据，设计内容始终以节点树为准。
    const fieldsById = new Map((fields || []).map(field => [String(field.id), field]))
    formFields.value = formNodes.value.map(node => {
      const field = nodeToField(node, fieldsById.get(String(node.id)))
      const source = boundEntityField(node)
      // 旧草稿在打开时显示新的控件，系统字段仍沿用实体目录的写保护。
      if (!isSystemEntity.value && isSystemEntityStatusField(source)) {
        field.componentType = 'select'
        if (source.editable === false) field.isReadonly = 1
      }
      return field
    })
    // 统一将 refEntityId 转为字符串，避免 el-select 类型不匹配显示原始值
    formFields.value.forEach(field => {
      if (field.refEntityId != null) {
        field.refEntityId = String(field.refEntityId)
      }
      if (field.childEntityId != null) {
        field.childEntityId = String(field.childEntityId)
      }
      if (isSubFormField(field)) {
        field.childEntityId = field.childEntityId || field.refEntityId || ''
        field.childRefFieldCode = field.childRefFieldCode || field.refFieldCode || ''
        field.relationType = field.relationType || 'ONE_TO_MANY'
        field.repeatable = field.relationType !== 'ONE_TO_ONE'
      }
    })
    formFields.value.forEach(restoreFieldConfig)
    await resolveReferencedEntityNames()
    enrichFieldCodes()
    nodeBaselines.value = new Map()
    formFields.value.forEach(rememberNodeBaseline)
  } catch (e) {
    console.error('加载表单字段失败:', e)
    if (strict) throw e
  }
}

/** 添加实体属性节点，仅初始化新节点的宽度；已有节点和用户手动设置的栅格不受影响。 */
function addField(entityField) {
  // 检查是否已存在
  if (isFieldInForm(entityField)) {
    ElMessage.warning('该字段已添加到表单')
    return
  }
  
  const stableId = `node_${Date.now()}_${Math.random().toString(36).slice(2, 8)}`
  const nodeType = entityField.fieldType === 'SUB_FORM'
    ? 'SUB_FORM'
    : 'FIELD'
  // 实体元数据以 id 标识字段，绑定推断使用表单字段的 fieldId，需在添加入口转换。
  const initialBinding = resolveFormNodeBinding({ ...entityField, fieldId: entityField.id }, nodeType)
  const parentId = resolveDefaultParentId(nodeType)
  const placement = nextNodePlacement(parentId)
  const newField = {
    id: stableId,
    nodeId: stableId,
    nodeKey: entityField.fieldCode,
    nodeType,
    parentId,
    revision: 0,
    orderKey: placement.orderKey,
    formId: formId,
    fieldId: entityField.id,
    bindingType: initialBinding.bindingType,
    bindingRef: initialBinding.bindingRef || '',
    relationCode: entityField.relationCode || '',
    fieldCode: entityField.fieldCode,
    fieldName: entityField.fieldName,
    fieldLabel: entityField.fieldName,
    fieldType: entityField.fieldType,
    componentType: !isSystemEntity.value && isSystemEntityStatusField(entityField)
      ? 'select' : getDefaultComponentType(entityField.fieldType),
    isRequired: entityField.isRequired ? 1 : 0,
    isReadonly: isSystemEntity.value || entityField.editable === false ? 1 : 0,
    isHidden: 0,
    validationRules: '',
    // 显式保存审批默认只读，保证设计器、运行时与后端提交校验使用同一权限语义。
    extensionConfig: stringifyConfig({
      modes: {
        approve: { editable: false }
      }
    }),
    gridSpan: resolveNewFormFieldGridSpan(viewConfig.value),
    sortOrder: placement.sortOrder
  }

  // 复制实体引用配置（统一将 refEntityId 转为字符串，避免 el-select 类型不匹配）
  if (entityField.refEntityId) {
    newField.refEntityId = String(entityField.refEntityId)
  }
  if (entityField.refEntityType) {
    newField.refEntityType = entityField.refEntityType
  }
  if (entityField.refListKey) {
    newField.refListKey = entityField.refListKey
  }
  if (entityField.childEntityId) {
    newField.childEntityId = String(entityField.childEntityId)
    newField.refEntityId = String(entityField.childEntityId)
  }
  if (entityField.childRefFieldCode) {
    newField.childRefFieldCode = entityField.childRefFieldCode
    newField.refFieldCode = entityField.childRefFieldCode
  }
  if (entityField.relationType) {
    newField.relationType = entityField.relationType
  }
  // 子表单默认展示
  if (isSubFormField(newField)) {
    newField.layout = 'form'
    newField.repeatable = newField.relationType !== 'ONE_TO_ONE'
    if (newField.refEntityId) {
      loadFormListByEntity(newField.refEntityId)
    }
  } else if (isSubListField(newField)) {
    newField.componentType = 'sub_list'
    newField.refListKey = entityField.refListKey || ''
    newField.subListShowSearch = true
    newField.subListShowPagination = true
    newField.subListShowToolbar = true
    newField.subListShowRowActions = true
    newField.subListPageSize = 10
    newField.subListMaxHeight = 420
    if (newField.refEntityId) {
      loadSubListOptions(newField.refEntityId, newField)
    }
  }

  newField.dictType = entityField.dictType
  if (Array.isArray(entityField.fileItems)) {
    newField.fileItems = cloneAttachmentItems(entityField.fileItems)
  }

  formFields.value.push(newField)
  // 连续添加字段时仅选中新节点，避免自动展开属性抽屉打断画布操作。
  selectField(newField)
  ElMessage.success('字段已添加')
}

// 判断是否为节字段
function isSectionField(field) {
  return (field?.fieldType || '').toUpperCase() === 'SECTION' ||
    (field?.componentType || '').toLowerCase() === 'section'
}

// 添加节
function addSection() {
  addContainerNode('TEXT', {
    label: '新节',
    componentProps: {
      text: '新节',
      textStyle: 'SECTION_TITLE'
    }
  })
}

function handleAddNodeCommand(command) {
  if (command === 'SECTION_TITLE') {
    addSection()
    return
  }
  addContainerNode(command)
}

/** 页面组件直接绑定组成关系，不再先创建一个无物理列的 SUB_FORM 实体字段。 */
function addRelationEditor(selection) {
  const model = buildRelationEditor(selection)
  const existing = formFields.value.find(node => node.bindingType === 'RELATION' && node.bindingRef === model.bindingRef)
  if (existing) { openFieldProperties(existing); return }
  const stableId = `node_relation_${Date.now()}_${Math.random().toString(36).slice(2, 8)}`
  const parentId = resolveDefaultParentId(model.nodeType)
  const placement = nextNodePlacement(parentId)
  const node = { ...model, id: stableId, nodeId: stableId, nodeKey: stableId,
    formId, revision: 0, parentId, orderKey: placement.orderKey, sortOrder: placement.sortOrder,
    validationRules: '', extensionConfig: '' }
  formFields.value.push(node)
  openFieldProperties(node)
  ElMessage.success('已添加主从编辑组件，保存并发布当前表单后生效')
}

/**
 * 从按钮面板创建内嵌按钮时，同步建立一个稳定动作插槽。这里只修改同一份
 * 本地草稿；随后“保存全部”会一起持久化按钮定义和节点树。
 */
function createActionSlotForButton({ buttonKey, buttonLabel } = {}) {
  if (isCustomRendererMode.value) {
    ElMessage.warning('整页自定义组件请使用其受控 formActionSlots 契约展示已有动作')
    return null
  }
  const normalizedButtonKey = String(buttonKey || 'custom_action')
    .toLowerCase()
    .replace(/[^a-z0-9_-]/g, '_')
  const baseKey = `action_slot_${normalizedButtonKey}`.slice(0, 64)
  let nodeKey = baseKey
  let suffix = 2
  const usedKeys = new Set(formFields.value.map(node =>
    String(node?.nodeKey || node?.id || '')
  ))
  while (usedKeys.has(nodeKey)) {
    const suffixText = `_${suffix++}`
    nodeKey = `${baseKey.slice(0, 64 - suffixText.length)}${suffixText}`
  }
  return addContainerNode('ACTION_SLOT', {
    nodeKey,
    label: `${buttonLabel || '自定义按钮'}操作区`,
    openProperties: false,
    notify: false
  })
}

function addContainerNode(nodeType, options = {}) {
  const tabSetNodes = availableTabSetNodes.value
  if (nodeType === 'TAB' && tabSetNodes.length === 0) {
    ElMessage.warning('请先创建 Tab 集合，再添加 Tab 页')
    return
  }
  const ts = Date.now()
  const typeLabels = {
    SECTION: '新区块',
    GRID: '新栅格',
    TAB_SET: '新 Tab 集合',
    TAB: '新 Tab',
    COLLAPSE: '新折叠面板',
    TEXT: '说明文本',
    REPEATER: '新明细表',
    ACTION_SLOT: '动作插槽'
  }
  const nodeLabel = options.label || typeLabels[nodeType] || '新节点'
  const componentProps = nodeType === 'TEXT'
    ? {
        text: nodeLabel,
        ...(options.componentProps || {})
      }
    : (options.componentProps || {})
  let stableId = options.nodeKey || `node_${nodeType.toLowerCase()}_${ts}`
  let collisionIndex = 2
  while (formFields.value.some(node =>
    String(node?.id) === String(stableId)
    || String(node?.nodeKey) === String(stableId)
  )) {
    stableId = `node_${nodeType.toLowerCase()}_${ts}_${collisionIndex++}`
  }
  const parentId = resolveDefaultParentId(nodeType)
  const placement = nextNodePlacement(parentId)
  const node = {
    id: stableId,
    nodeId: stableId,
    nodeKey: stableId,
    nodeType,
    parentId,
    revision: 0,
    orderKey: placement.orderKey,
    formId: formId,
    fieldId: null,
    fieldCode: stableId,
    fieldName: nodeLabel,
    fieldLabel: nodeLabel,
    fieldType: nodeType === 'REPEATER' ? 'SUB_FORM' : nodeType,
    componentType: nodeType === 'REPEATER'
      ? 'sub_form'
      : nodeType.toLowerCase(),
    bindingType: 'NONE',
    bindingRef: null,
    isRequired: 0,
    isReadonly: 1,
    isHidden: 0,
    componentProps: stringifyConfig(componentProps),
    validationRules: '',
    extensionConfig: '',
    gridSpan: 24,
    sortOrder: placement.sortOrder
  }
  formFields.value.push(node)
  if (options.openProperties !== false) {
    openFieldProperties(node)
  }
  if (nodeType === 'TAB' && !node.parentId) {
    ElMessage.info('请选择“所属 Tab 集合”后再保存当前 Tab 页')
  } else if (options.notify !== false) {
    ElMessage.success(`${nodeLabel}已添加`)
  }
  return node
}

// 选择字段
function selectField(field) {
  selectedRelatedKey.value = ''
  selectedField.value = field
  if (propertyDrawerVisible.value) {
    prepareFieldProperties(field)
  }
}

// 手动打开节点属性或新增容器节点时展开抽屉；新增实体字段仅选中。
function openFieldProperties(field) {
  selectedRelatedKey.value = ''
  selectedField.value = field
  propertyDrawerVisible.value = true
  prepareFieldProperties(field)
}

function prepareFieldProperties(field) {
  childFormReleases.value = []
  subListOptions.value = []
  if (field && isSubFormField(field)) {
    field.childEntityId = field.childEntityId || field.refEntityId || ''
    field.childRefFieldCode = field.childRefFieldCode || field.refFieldCode || ''
    field.relationType = field.relationType || 'ONE_TO_MANY'
    field.repeatable = field.relationType !== 'ONE_TO_ONE'
    const refEntityId = field.childEntityId || field.refEntityId || entityInfo.value.id
    loadFormListByEntity(refEntityId)
    if (field.childFormId || field.refFormId) {
      loadChildFormReleases(
        field.childFormId || field.refFormId,
        field,
        true
      )
    }
  } else if (field && isSubListField(field)) {
    field.componentType = 'sub_list'
    field.refListKey = field.refListKey || ''
    field.subListShowSearch = field.subListShowSearch !== false
    field.subListShowPagination =
      field.subListShowPagination !== false
    field.subListShowToolbar =
      field.subListShowToolbar !== false
    field.subListShowRowActions =
      field.subListShowRowActions !== false
    field.subListPageSize = Number(field.subListPageSize) || 10
    field.subListMaxHeight = Number(field.subListMaxHeight) || 420
    if (field.refEntityId) {
      loadSubListOptions(field.refEntityId, field).then(lists => {
        const selected = lists.find(item =>
          item.listKey === field.refListKey
        )
        if (selected) {
          loadSubListTargetFields(
            field.refEntityId,
            selected,
            field
          )
        } else if (field === selectedField.value) {
          subListTargetFields.value = []
        }
      })
    }
  }
}

function designChildrenFor(parentId) {
  return designChildrenMap.value.get(parentId || '') || []
}

// 移除字段
async function removeField(index) {
  const field = formFields.value[index]
  if (field?.revision > 0 && form.value.id) {
    try {
      await deleteFormNode(form.value.id, field.id, field.revision)
    } catch (error) {
      handleRevisionConflict(error, field)
      return
    }
  }
  formFields.value.splice(index, 1)
  if (selectedField.value && !formFields.value.includes(selectedField.value)) {
    selectedField.value = null
  }
  if (form.value.id) {
    const latest = await getFormById(form.value.id)
    form.value.revision = latest.revision
  }
  await loadDiff()
}

async function removeNode(field) {
  if (gridResizeInProgress.value) return
  const children = designChildrenFor(field.id)
  if (children.length) {
    ElMessage.warning(`当前节点包含 ${children.length} 个直接子节点，请先移动或删除子节点`)
    return
  }
  const index = formFields.value.findIndex(item => item.id === field.id)
  if (index >= 0) await removeField(index)
}

async function moveNode({ node, direction }) {
  const siblings = designChildrenFor(node.parentId || '')
  const siblingIndex = siblings.findIndex(item => item.id === node.id)
  const targetIndex = siblingIndex + direction
  if (siblingIndex < 0 || targetIndex < 0 || targetIndex >= siblings.length) return
  await handleNodeDrop({
    node,
    newParentId: node.parentId || '',
    newIndex: targetIndex
  })
}

function canDropNode(node, targetParentId) {
  return !canvasNodeDragDisabled.value
    && validateFormNodeDrop(formFields.value, node, targetParentId).valid
}

/**
 * 校验并更新拖拽节点的父容器与同级顺序；已保存且无本地修改的节点立即写入草稿。
 * 含新节点或未保存属性时交由“保存全部”一起提交，避免引用服务器尚不存在的容器或丢失编辑。
 */
async function handleNodeDrop({ node, newParentId, newIndex, afterRelatedContents = [] }) {
  if (!node || canvasNodeDragDisabled.value) return
  const plan = buildFormNodeDropPlan(
    formFields.value,
    node,
    newParentId,
    newIndex
  )
  if (!plan.valid) {
    ElMessage.warning(plan.message || '该节点不能移动到目标容器')
    return
  }
  const currentSiblings = designChildrenFor(node.parentId || '')
  const currentIndex = currentSiblings.findIndex(item =>
    String(item.id) === String(node.id)
  )
  if (String(node.parentId || '') === String(plan.parentId)
      && currentIndex === plan.targetIndex && !afterRelatedContents.length) {
    return
  }

  // 必须在更新位置前检查本地修改，否则当前这次移动本身也会被误判为已有未保存编辑。
  const hasPendingNodeChanges = hasUnsavedNodeChanges()
  // 关联原来位于容器尾部。下方插入字段后改为该字段的前锚点，保证保存和运行顺序一致。
  afterRelatedContents.forEach(item => {
    item.anchorType = 'FORM_NODE'
    item.anchorKey = String(node.nodeKey || node.id)
    item.config.presentation.anchorSide = 'BEFORE'
    item.config.presentation.position = 'INLINE'
  })
  node.parentId = plan.parentId
  plan.orderedSiblings.forEach((item, index) => {
    item.sortOrder = index
  })
  applyLocalSiblingOrder(node, plan.targetIndex, plan.orderedSiblings)

  if (!form.value.id || !node.revision || hasPendingNodeChanges || afterRelatedContents.length) {
    ElMessage.success('节点位置已调整，保存草稿后写入服务器')
    return
  }

  const selectedNodeId = selectedField.value?.id
  reorderingNode.value = true
  const saved = await persistNodeOrder(
    node,
    plan.targetIndex,
    plan.orderedSiblings
  )
  await loadFormFields()
  if (selectedNodeId) {
    selectedField.value = nodeById(selectedNodeId) || null
  }
  reorderingNode.value = false
  if (saved) {
    ElMessage.success('节点位置已保存到草稿，发布后生效')
  }
}

function applyLocalSiblingOrder(node, targetIndex, orderedSiblings) {
  const previous = orderedSiblings[targetIndex - 1]
  const next = orderedSiblings[targetIndex + 1]
  const previousOrder = Number(previous?.orderKey || 0)
  const nextOrder = Number(next?.orderKey || 0)
  if (!previous && nextOrder > 1) {
    node.orderKey = Math.max(1, Math.floor(nextOrder / 2))
    return
  }
  if (previous && !next) {
    node.orderKey = previousOrder + FORM_NODE_ORDER_STEP
    return
  }
  if (previous && next && nextOrder - previousOrder > 1) {
    node.orderKey = previousOrder + Math.floor((nextOrder - previousOrder) / 2)
    return
  }
  orderedSiblings.forEach((item, index) => {
    item.orderKey = (index + 1) * FORM_NODE_ORDER_STEP
  })
}

async function persistNodeOrder(field, newIndex, orderedSiblings = formFields.value) {
  if (!form.value.id || !field?.revision) return false
  const previous = orderedSiblings[newIndex - 1]
  const next = orderedSiblings[newIndex + 1]
  try {
    const saved = await reorderFormNode(form.value.id, field.id, {
      expectedRevision: field.revision,
      parentId: field.parentId || null,
      previousNodeId: previous?.parentId === field.parentId ? previous.id : null,
      nextNodeId: next?.parentId === field.parentId ? next.id : null
    })
    Object.assign(field, {
      revision: saved.revision,
      orderKey: saved.orderKey,
      parentId: saved.parentId || ''
    })
    rememberNodeBaseline(field)
    const latest = await getFormById(form.value.id)
    form.value.revision = latest.revision
    await loadDiff()
    return true
  } catch (error) {
    handleRevisionConflict(error, field)
    return false
  }
}

// 打开事件配置弹框
function openEventConfig() {
  if (!selectedField.value) return
  currentEventField.value = selectedField.value
  showEventConfig.value = true
}

// 保存事件配置
function handleSaveEvent(events) {
  if (!currentEventField.value) return
  writeFieldScripts(currentEventField.value, events)
  ElMessage.success('脚本已更新，请保存当前节点并发布表单')
}

/** 子表字段使用最近子表容器的实体；身份尚未解析时不回退到父实体。 */
function customValidationEntityCode(field) {
  let parent = nodeById(field?.parentId)
  const seen = new Set()
  while (parent && !seen.has(parent.id)) {
    seen.add(parent.id)
    if (['SUB_FORM', 'REPEATER'].includes(nodeTypeOf(parent))) {
      return entityCodeById.value[String(parent.childEntityId || parent.refEntityId)] || ''
    }
    parent = nodeById(parent.parentId)
  }
  return entityInfo.value?.entityCode || ''
}

/** 与发布字段投影一致，未绑定实体字段的展示节点不提供值校验。 */
function canConfigureCustomValidation(field) {
  return nodeTypeOf(field) === 'FIELD' && resolveFormNodeBinding(field, 'FIELD').bindingType === 'ENTITY_FIELD'
}

function updateValidationConfig(key, value) {
  if (!selectedField.value) return
  // 不适用项也会挂载；忽略控件初始化的规范化事件，避免浏览配置时改动节点。
  const capability = {
    minLength: 'length', maxLength: 'length',
    min: 'range', max: 'range', format: 'format', pattern: 'pattern'
  }[key]
  if (key === 'customValidators' ? !canConfigureCustomValidation(selectedField.value)
    : !canConfigureSelectedNodeValidation.value || !selectedValidationCapabilities.value[capability]) return
  selectedField.value.validationRules = stringifyConfig(
    normalizeFormFieldValidation(
      selectedField.value.fieldType,
      {
        ...selectedValidationConfig.value,
        [key]: value
      },
      selectedField.value.fieldCode
        || selectedField.value.bindingRef
        || selectedField.value.nodeKey
    )
  )
}

/**
 * 更新当前字段的表单级唯一规则。唯一规则嵌入 validationRules，因而会随
 * 当前表单草稿和发布快照保存，不会修改实体字段自身的 isUnique 配置。
 */
function persistSelectedUniqueness(rule) {
  if (!selectedField.value || !canConfigureSelectedNodeUniqueness.value) return
  const fieldCode = selectedField.value.fieldCode
    || selectedField.value.bindingRef
    || selectedField.value.nodeKey
  selectedField.value.validationRules = stringifyConfig(
    normalizeFormFieldValidation(
      selectedField.value.fieldType,
      {
        ...selectedValidationConfig.value,
        uniqueness: normalizeFormFieldUniqueness(rule, fieldCode)
      },
      fieldCode
    )
  )
}

function updateSelectedUniqueness(key, value) {
  persistSelectedUniqueness({
    ...selectedUniquenessConfig.value,
    [key]: value
  })
}

function updateSelectedUniquenessPrecheck(key, value) {
  persistSelectedUniqueness({
    ...selectedUniquenessConfig.value,
    precheck: {
      ...selectedUniquenessConfig.value.precheck,
      [key]: value
    }
  })
}

function persistSelectedUniquenessCondition() {
  persistSelectedUniqueness({
    ...selectedUniquenessConfig.value,
    condition: createFlowConditionConfig(
      selectedUniquenessConditionRoot.value
    )
  })
}

/**
 * 切换纯前端的正则测试区域；测试文本和结果不写入 validationRules，保存节点时不会持久化。
 */
function toggleRegexTest() {
  regexTestVisible.value = !regexTestVisible.value
}

function resetRegexTest() {
  regexTestVisible.value = false
  regexTestValue.value = ''
  regexTestTouched.value = false
}

/** 保存节点和整表草稿前检查配置；未完成的规则定位到对应页签并抛出可读错误。 */
function validateNodeValidationRules(field) {
  const stateError = getFieldDefaultError(field) || getCascaderBindingError(field) || getFieldStateConditionError(field)
  if (stateError) {
    selectedField.value = field
    activeNodeSettingsTab.value = 'basic'
    propertyDrawerVisible.value = true
    const label = field.fieldLabel || field.fieldName || field.fieldCode || '当前字段'
    throw new Error(`“${label}”${stateError}`)
  }
  const linkageError = getFieldLinkageDraftError(field, {
    querySourceAvailable: nodeInheritsOptionsInterface(field),
    fieldCodes: entityFields.value.map(item => item.fieldCode).filter(code => code !== field.fieldCode)
  })
  const attachmentError = getAttachmentConditionError(field, attachmentItemsForField(field))
  if (linkageError || attachmentError) {
    selectedField.value = field
    activeNodeSettingsTab.value = linkageError ? 'interaction' : 'rules'
    propertyDrawerVisible.value = true
    const label = field.fieldLabel || field.fieldName || field.fieldCode || '当前字段'
    throw new Error(`“${label}”${linkageError || attachmentError}`)
  }
  const config = safeParseConfig(field?.validationRules)
  const patternError = getRuntimeRegexPatternError(config.pattern)
  const label =
    field?.fieldLabel || field?.fieldName || field?.fieldCode || '当前字段'
  if (patternError) throw new Error(`“${label}”${patternError}`)
  const customErrors = validateCustomValidationConfig(config.customValidators, field, customValidationEntityCode(field))
  if (config.customValidators?.rules?.length && !canConfigureCustomValidation(field)) customErrors.unshift('自定义校验需要绑定实体字段')
  const comparison = getCrossFieldConfig({ validationRules: config })
  if (comparison) customErrors.push(...validateCrossFieldConfiguration(comparison, field, crossFieldCandidateFields.value))
  const remote = config.customValidators?.rules?.find?.(rule => rule?.name === 'remote_field_precheck')
  if (remote && (!crossFieldCandidateFields.value.some(item => item.id === field.id)
      || remote.params?.fieldCodes?.some?.(code => code === field.fieldCode
        || !crossFieldCandidateFields.value.some(item => item.fieldCode === code)))) {
    customErrors.push('字段预检的关联字段必须属于当前表单')
  }
  if (customErrors.length) {
    selectedField.value = field
    activeNodeSettingsTab.value = 'rules'
    propertyDrawerVisible.value = true
    throw new Error(`“${label}”${customErrors[0]}`)
  }
  if (!config.uniqueness) return
  const uniquenessValidation = validateFormFieldUniqueness(
    config.uniqueness,
    field?.fieldCode || field?.bindingRef || field?.nodeKey
  )
  if (!uniquenessValidation.valid) {
    throw new Error(`“${label}”${uniquenessValidation.errors[0]}`)
  }
}

function updateSelectedNodeConfig(key, value) {
  if (!selectedField.value) return
  // 显示不适用配置不代表允许写入，控件挂载时的默认值规范化也须遵守节点能力。
  if (key === 'showWordLimit' ? !isFieldNode.value || !canConfigureSelectedWordLimit.value
    : !selectedNodePropertySchema.value.configKeys.includes(key)) return
  selectedField.value.componentProps = stringifyConfig({
    ...selectedNodeConfig.value,
    [key]: value
  })
}

/** 切换唯一组件并锁定其版本，平台校验、联动与子表关系不随控件切换被清空。 */
/** 切到自定义时用实体说明预填，避免用户从空白开始重写一段相同的话。 */
function handleHelpTextModeChange(mode) {
  const field = selectedField.value
  if (!field || mode !== 'CUSTOM') return
  if (!field.helpText && field.inheritedHelpText) field.helpText = field.inheritedHelpText
}

function handleCompatibleComponentChange() {
  if (!selectedField.value) return
  const field = selectedField.value
  if (!availableFormFieldComponentOptions.value.some(option => option.value === field.componentType)) {
    ElMessage.warning('该组件与当前节点不兼容，已恢复默认组件')
    field.componentType = isFieldNode.value ? getDefaultComponentType(field.fieldType) : 'sub_form'
  }
  const descriptor = getFormFieldComponentDescriptor(field.componentType)
  const definition = activeExtensionMap.value.get(`FIELD:${field.componentType}`)
  const custom = hasFormFieldComponent(field.componentType)
  field.componentVersion = custom ? (definition?.version || descriptor?.version || 1) : null
  field.snapshotVersion = custom ? (definition?.snapshotVersion || descriptor?.snapshotVersion || 1) : null
  // 这些配置由平台消费，独立于组件参数 Schema；仅清理前一控件的专属参数。
  const previousConfig = safeParseConfig(field.componentProps)
  if (field.componentType !== 'cascader' && (field.cascaderDataSourceDraft || previousConfig.cascaderSource)) {
    // 级联接口的请求包含路径协议，切换组件后不能作为普通选择字段的候选接口执行。
    const bindings = { ...parseDocument(field.dataSourceBindings) }
    delete bindings.FIELD_OPTIONS
    field.dataSourceBindings = bindings
    field.cascaderDataSourceDraft = undefined
  }
  const platformKeys = [
    'events', 'modeAccess', 'linkageRules', 'subFormConfig', 'subListConfig',
    'refConfig', 'fileItems', 'attachmentItemRequiredRules', 'showPadding', 'showBorder'
  ]
  field.componentProps = stringifyConfig(Object.fromEntries(
    platformKeys.filter(key => Object.hasOwn(previousConfig, key)).map(key => [key, previousConfig[key]])
  ))
}

function getModeAccessValue(mode, key) {
  if (!isFieldNode.value) {
    const access = selectedNodeConfig.value.modeAccess?.[mode]
    return String(access || '').toUpperCase() !== 'HIDDEN' && access?.visible !== false
  }
  const extension = safeParseConfig(selectedField.value?.extensionConfig)
  const value = extension?.modes?.[mode]?.[key]
  return value !== false
}

function updateModeAccess(mode, key, value) {
  if (!selectedField.value || !canConfigureSelectedNodeModeAccess.value) return
  // 非字段节点只保存显示开关，避免把整体只读/必填误施加给所有后代。
  if (!isFieldNode.value) {
    if (key === 'visible') updateSelectedNodeConfig('modeAccess', {
      ...(selectedNodeConfig.value.modeAccess || {}), [mode]: { visible: value }
    })
    return
  }
  if (key === 'editable' && modeOptions.find(item => item.value === mode)?.editable === false) return
  const extension = safeParseConfig(selectedField.value.extensionConfig)
  selectedField.value.extensionConfig = stringifyConfig({
    ...extension,
    modes: {
      ...(extension.modes || {}),
      [mode]: {
        ...(extension.modes?.[mode] || {}),
        [key]: value
      }
    }
  })
}

// 引用实体变化时加载表单列表
function handleRefEntityChange(entityId) {
  loadFormListByEntity(entityId || entityInfo.value.id)
}

function nodeInheritsOptionsInterface(field) {
  return field?.bindingType === 'ENTITY_FIELD' && entityFields.value.some(item => item.optionsInterfaceId
    && ((field.fieldId && String(item.id) === String(field.fieldId)) || item.fieldCode === field.fieldCode))
}

function cascaderUsesInterface(field) {
  return field?.componentType === 'cascader' && safeParseConfig(field.componentProps).cascaderSource === 'INTERFACE'
}

function isDataPickerField(field) {
  return String(field?.componentType || '').toLowerCase() === 'data_picker'
}

/** 弹窗与节点草稿分别维护配置；取消时丢弃弹窗中改动的参数和接口映射。 */
function openComponentConfig() {
  if (!canConfigureSelectedComponent.value) return
  const field = selectedField.value
  const draft = { ...field }
  for (const key of componentConfigDraftKeys) {
    if (field[key] && typeof field[key] === 'object') draft[key] = safeParseConfig(field[key])
  }
  componentConfigOwner = field
  componentConfigDraft.value = draft
  componentConfigError.value = ''
  componentConfigVisible.value = true
}

/** 确认只合并组件配置，保存动作和节点修订号仍由设计器管理。 */
function confirmComponentConfig() {
  const field = selectedField.value
  const draft = componentConfigDraft.value
  if (!field || !draft || field !== componentConfigOwner || field.componentType !== draft.componentType) return
  componentConfigError.value = componentSchemaEditor.value?.validationError
    || getCascaderBindingError(draft, { requireInterface: false })
    || (isDataPickerField(draft) && Object.values(draft.pickerInputErrors || {})[0]) || ''
  if (componentConfigError.value) return
  for (const key of componentConfigDraftKeys) {
    if (JSON.stringify(field[key]) !== JSON.stringify(draft[key])) field[key] = draft[key]
  }
  componentConfigVisible.value = false
}

/** 提示配置进度。字段描述接口需要先保存绑定再预览，因此缺少字段说明仍可确认并保存草稿。 */
function getDataPickerSetupIssue(field) {
  if (!isDataPickerField(field)) return ''
  const config = safeParseConfig(field.componentProps)
  if (isDictionaryPicker(config)) {
    if (!supportsDictionaryPicker(field.fieldType, field.dictType)) return '数据字典来源仅支持字符串属性或已绑定数据字典的单选属性'
    if (!config.pickerDict?.dictCode) return '请选择数据选择器的数据字典'
    if (String(field.fieldType).toUpperCase() === 'SELECT' && config.pickerDict.dictCode !== field.dictType) return '请选择单选属性已绑定的数据字典'
    return ''
  }
  if (isEntityListPicker(config)) {
    if (!config.pickerList?.entityId || !config.pickerList?.listKey) return '请选择数据选择器的目标实体和已发布列表'
  } else {
    const hasBinding = usage => getFormDataSourceBindings(field, usage).some(binding => binding.enabled !== false)
    if (!hasBinding('FIELD_PICKER_QUERY') || !hasBinding('FIELD_PICKER_RESOLVE')) return '请选择分页查询和按标识查询接口'
    const hasDescription = hasBinding('FIELD_PICKER_SCHEMA')
    const schemaMode = pickerSchemaSource(config, hasDescription)
    if (schemaMode === 'INTERFACE' && !hasDescription) return '请选择字段描述接口'
    if (schemaMode !== 'DEFAULT') {
      if (!config.pickerSchema) return '请配置数据选择器的返回字段'
      try { normalizePickerSchema(config.pickerSchema) } catch (error) { return error.message }
    }
  }
  if (pickerWriteMode(config, field.fieldType) === 'FIELD' && !config.pickerWriteField) return '请选择写入当前字段的来源字段'
  return ''
}

function readNodeDataSourceBinding(field, usage) {
  const binding = parseDocument(field?.dataSourceBindings)[usage] || {}
  return {
    extensionId: resolveInterfaceExtensionId(binding, interfacesByUsage.value[usage] || []),
    inputMappingText: stringifyConfig(binding.inputMapping || {}),
    outputMappingText: stringifyConfig(binding.outputMapping || {})
  }
}

function readCascaderBinding(field) {
  return field?.cascaderDataSourceDraft || readNodeDataSourceBinding(field, 'FIELD_OPTIONS')
}

function updateCascaderBinding(key, value) {
  componentConfigDraft.value.cascaderDataSourceDraft = { ...draftCascaderBinding.value, [key]: value }
}

function updateCascaderNodeField(key, name) {
  const { cascaderNodeFields, ...config } = selectedComponentConfig.value
  const nodeFields = { ...cascaderNodeFields }
  if (name) nodeFields[key] = name
  else delete nodeFields[key]
  if (Object.keys(nodeFields).length) config.cascaderNodeFields = nodeFields
  selectedComponentConfig.value = config
}

/** 级联参数与接口映射分别编辑，保存前拦截缺少接口和未写完的 JSON。 */
function getCascaderBindingError(field, { requireInterface = true } = {}) {
  if (!cascaderUsesInterface(field)) return ''
  const { extensionId, inputMappingText, outputMappingText } = readCascaderBinding(field)
  if (requireInterface && !extensionId) return '请在级联选择配置中选择数据接口'
  try {
    parseJsonConfig(inputMappingText, { fieldName: '级联接口输入映射' })
    parseJsonConfig(outputMappingText, { fieldName: '级联接口输出映射' })
    return ''
  } catch (error) {
    return error.message
  }
}

async function loadDataSources({ strict = false } = {}) {
  if (!form.value.id) {
    interfaceExtensions.value = []
    interfacesByUsage.value = {}
    return
  }
  try {
    const usages = formDataSourceUsages.map(item => item.value)
    const rows = await Promise.all(usages.map(async usage => [
      usage,
      await uiExtensionApi.availableInterfaces({
        ownerType: 'FORM',
        ownerId: form.value.id,
        bindingCode: usage
      }).catch(error => {
        if (strict) throw error
        return []
      })
    ]))
    interfacesByUsage.value = Object.fromEntries(
      rows.map(([usage, items]) => [
        usage,
        normalizeInterfaceExtensions(items)
      ])
    )
    const unique = new Map()
    Object.values(interfacesByUsage.value).flat().forEach(item => {
      unique.set(item.extensionId, item)
    })
    interfaceExtensions.value = [...unique.values()]
    // 节点先于接口目录加载；目录就绪后再把历史绑定投影到当前用途的 extensionId。
    formFields.value.forEach(field => {
      if (field.dataSourceUsage) {
        loadNodeDataSourceUsage(field, field.dataSourceUsage)
      }
      // 独立配置区需要把已解析的接口标识归到原用途，切换通用绑定时不会丢失。
      for (const usage of ['FIELD_DEFAULT', 'FIELD_OPTIONS']) {
        const binding = field.dataSourceBindings?.[usage]
        if (binding && !binding.extensionId) {
          const extensionId = resolveInterfaceExtensionId(binding, interfacesByUsage.value[usage] || [])
          if (extensionId) field.dataSourceBindings[usage] = { ...binding, extensionId }
        }
      }
    })
  } catch (error) {
    console.error('加载扩展接口失败:', error)
    interfaceExtensions.value = []
    interfacesByUsage.value = {}
    if (strict) throw error
  }
}

async function loadDiff({ strict = false } = {}) {
  diffLoadSucceeded.value = false
  if (!form.value.id) {
    diffInfo.value = { changed: true, changedSections: ['form', 'nodes'] }
    return
  }
  try {
    diffInfo.value = await getFormDiff(form.value.id)
    diffLoadSucceeded.value = true
  } catch (error) {
    diffInfo.value = { changed: true, changedSections: [] }
    if (strict) throw error
  }
}

function isRevisionConflict(error) {
  return error?.status === 409
    || error?.errorCode === 'CONFIG_REVISION_CONFLICT'
}

function handleRevisionConflict(error, field) {
  if (isRevisionConflict(error)) {
    ElMessage.warning('配置已被其他人修改，已保留服务器当前配置，请重新确认')
    if (field && error.currentData) {
      const refreshed = nodeToField(error.currentData, field)
      Object.assign(field, refreshed)
    }
    return true
  }
  ElMessage.error(error?.message || '保存失败')
  return false
}

async function refreshDraftStateAfterSaveFailure({ preserveNodes = false } = {}) {
  if (!form.value.id) return
  try {
    await loadFormInfo()
    if (!preserveNodes) {
      await loadFormFields()
    }
    await loadDiff()
  } catch (error) {
    console.error('保存失败后刷新草稿状态失败:', error)
  }
}

async function ensureFormMetadata() {
  if (form.value.id) return form.value.id
  const eid = entityId || form.value.entityId
  if (!form.value.formName || !form.value.formKey || !eid) {
    throw new Error('请先填写表单名称、标识和实体')
  }
  const created = await createForm({
    ...form.value,
    entityId: eid,
    viewConfig: stringifyConfig(viewConfig.value)
  })
  form.value = { ...form.value, ...created }
  rememberPersistedFormButtonKeys()
  formActionPersistenceRevision.value += 1
  isEdit.value = true
  return created.id
}

async function saveSelectedNode() {
  if (savingNode.value || saving.value || gridResizeInProgress.value) return
  const field = selectedField.value
  if (!field) return
  if (isTabNode.value && !field.parentId) {
    ElMessage.warning('请选择所属 Tab 集合后再保存 Tab 页')
    return
  }
  if (field.parentId) {
    const parent = nodeById(field.parentId)
    if (!isValidParentCandidate(parent, field)) {
      ElMessage.warning('当前父容器不兼容，或节点树会形成循环/超过 8 层')
      return
    }
  } else if (!canPlaceFormNodeAtRoot(selectedNodeType.value)
      || getSubtreeHeight(field.id) > FORM_NODE_MAX_DEPTH) {
    ElMessage.warning('当前节点不能放在根节点，或节点树超过 8 层')
    return
  }
  try {
    validateNodeValidationRules(field)
  } catch (error) {
    ElMessage.warning(error.message)
    return
  }
  savingNode.value = true
  try {
    await referenceListSettings.validateMappings(field)
    const currentFormId = await ensureFormMetadata()
    await ensureChildFormReleaseBinding(field)
    await ensureSubListBinding(field)
    validateNodeDataSourceMappings(field)
    const payload = fieldToNodePayload(field, {
      forPatch: field.revision > 0
    })
    let saved
    if (field.revision > 0) {
      saved = await patchFormNode(
        currentFormId,
        field.id,
        {
          expectedRevision: field.revision,
          ...payload
        }
      )
    } else {
      saved = await createFormNode(currentFormId, payload)
    }
    const refreshed = nodeToField(saved, field)
    Object.assign(field, refreshed)
    rememberStoredFormNode(saved)
    rememberNodeBaseline(field)
    const latest = await getFormById(currentFormId)
    form.value.revision = latest.revision
    await loadDiff()
    ElMessage.success('当前节点已保存，尚未发布')
  } catch (error) {
    if (isRevisionConflict(error)) ElMessage.warning('配置已被其他人修改，当前输入已保留，请刷新后重新确认')
    else showRequestError(error, error?.message || '保存节点失败，输入已保留')
  } finally {
    savingNode.value = false
  }
}

/** 只校验保存协议允许的绑定，退役用途随节点保存清理。 */
function validateNodeDataSourceMappings(field) {
  if (!field) return
  syncNodeDataSourceBinding(field, { throwOnError: true })
  const allowedUsages = getFormNodeDataSourceUsages(nodeTypeOf(field))
  const label = field.fieldLabel || field.fieldName || field.fieldCode || '当前节点'
  Object.entries(parseDocument(field.dataSourceBindings)).forEach(
    ([usage, binding]) => {
      if (!allowedUsages.includes(usage.trim().toUpperCase())) return
      if (usage === 'FIELD_DEFAULT' && field.defaultDataSourceDraft) return
      if (usage === 'FIELD_OPTIONS' && field.componentType === 'cascader'
          && (!cascaderUsesInterface(field) || field.cascaderDataSourceDraft)) return
      if (!binding || typeof binding !== 'object') {
        throw new Error(`${label}${usage}绑定格式无效`)
      }
      if (!binding.extensionId) {
        throw new Error(`${label}${usage}必须配置扩展接口`)
      }
      for (const [mappingLabel, mapping] of [['输入映射', binding.inputMapping], ['输出映射', binding.outputMapping]]) {
        // 草稿编辑器接收 JSON 文本，已保存的节点返回解析后的映射对象。
        const mappingText = typeof mapping === 'string' ? mapping : JSON.stringify(mapping ?? {})
        parseJsonConfig(mappingText, { fieldName: `${label}${usage}${mappingLabel}` })
      }
    }
  )
}

/**
 * 草稿只校验按钮配置结构，允许先设计样式、后接入点击事件。
 * 发布时才重新读取事件绑定并检查完整性，避免面板缓存掩盖缺失或遗留的绑定。
 * @param {object} options 校验阶段选项；requireEventBindings 仅在发布时启用。
 * @returns {Promise<boolean>} 校验是否通过；失败时展示原因并打开按钮设置。
 */
async function validateFormActionsForPersistence({ requireEventBindings = false } = {}) {
  let eventBindings = []
  // 草稿保存不能依赖尚未准备好的事件接口，也不应因事件查询失败丢失设计进度。
  if (requireEventBindings && form.value.id) {
    try {
      const rows = await uiEventBindingApi.list('FORM', String(form.value.id))
      eventBindings = Array.isArray(rows) ? rows : []
    } catch (error) {
      console.error('校验表单按钮事件绑定失败:', error)
      showRequestError(error, '暂时无法校验按钮事件绑定，请稍后重试')
      return false
    }
  }
  const result = validateFormActionConfiguration({
    actionBar: viewConfig.value.actionBar,
    nodes: formFields.value,
    eventBindings,
    requireEventBindings
  })
  if (result.valid) return true

  const messages = result.errors.slice(0, 3).map(item => item.message)
  const remaining = result.errors.length - messages.length
  ElMessage.warning({
    message: `${messages.join('；')}${remaining > 0 ? `；另有 ${remaining} 项` : ''}`,
    duration: 6500
  })
  openFormSettings('actions')
  return false
}

async function handlePublish() {
  if (gridResizeInProgress.value) return
  if (!form.value.id) {
    ElMessage.warning('请先保存草稿')
    return
  }
  if (!validateRendererForPublish()) return
  const scriptErrors = validateFieldScriptConfiguration(formFields.value)
  if (scriptErrors.length) {
    ElMessage.warning({ message: `前端事件配置需要处理：${scriptErrors.slice(0, 3).map(item => item.message).join('；')}`, duration: 6500 })
    return
  }
  // 发布前统一落库节点与关联属性；任一步失败均停止，不发布旧草稿。
  if (hasUnsavedLocalChanges() && !await handleSave()) return
  if (!await validateFormActionsForPersistence({ requireEventBindings: true })) return
  const diff = await getFormDiff(form.value.id)
  if (!diff.changed) {
    ElMessage.info('当前草稿与已发布配置一致')
    return
  }
  publishDialogVisible.value = true
}

async function handlePublished(release) {
  await loadFormInfo()
  await loadDiff()
  ElMessage.success('表单已发布，所有引用入口立即使用当前配置')
    }

function describePublishChanges(diff) {
  const labels = (diff.changedItems || [])
    .slice(0, 8)
    .map(item => `${changeTypeLabel(item.changeType)}${item.label || item.id}`)
  if (labels.length) {
    const remaining = Math.max(0, (diff.changedItems?.length || 0) - labels.length)
    return `${labels.join('、')}${remaining ? `等 ${remaining + labels.length} 项` : ''}`
  }
  return diff.changedSections?.join('、') || '当前草稿'
}

function changeTypeLabel(changeType) {
  return {
    ADDED: '新增：',
    UPDATED: '修改：',
    MOVED: '移动：',
    REMOVED: '删除：'
  }[changeType] || '修改：'
}

async function showReleaseHistory() {
  await releaseHistoryDialogRef.value?.open()
}

async function openRuntimeCode() {
  if (initializing.value) {
    ElMessage.info('表单配置仍在加载，请稍候')
    return
  }
  runtimeCodeLoading.value = true
  try {
    let orderedFields = [...formFields.value].sort((left, right) =>
      Number(left.orderKey || left.sortOrder || 0)
        - Number(right.orderKey || right.sortOrder || 0)
    )
    try {
      orderedFields = orderFormNodesParentFirst(formFields.value)
    } catch {
      // Invalid local hierarchy is still inspectable in its current order.
    }
    const currentFormId = String(form.value.id || '')
    const [eventBindings, releases] = await Promise.all([
      currentFormId
        ? uiEventBindingApi.list('FORM', currentFormId).catch(() => [])
        : Promise.resolve([]),
      currentFormId
        ? getFormRuntimeRelease(currentFormId)
            .then(current => current ? [current] : [])
            .catch(() => [])
        : Promise.resolve([])
    ])
    const draftSnapshot = buildFormDraftRuntimeSnapshot({
      form: {
        ...form.value,
        entityId: form.value.entityId || entityId,
        viewConfig: viewConfig.value
      },
      legacyFields: orderedFields.map((field, index) =>
        fieldToNodeEntity(field, index)
      ),
      nodes: orderedFields.map(field => fieldToNodePayload(field)),
      eventBindings: Array.isArray(eventBindings) ? eventBindings : []
    })
    draftSnapshot.viewCompositions = JSON.parse(JSON.stringify(relatedContents.value))
    const activeRelease = selectRuntimeRelease(
      releases,
      form.value.activeReleaseId
    )
    const published = activeRelease?.snapshotDocument
      ? buildRuntimeCodeArtifact({
          configType: 'FORM',
          configLabel: form.value.formName || form.value.formKey || '表单',
          source: 'PUBLISHED',
          snapshot: safeParseConfig(activeRelease.snapshotDocument)
        })
      : null
    runtimeCodeDialogRef.value?.open({
      type: 'FORM',
      label: form.value.formName || form.value.formKey || '新建表单',
      draft: buildRuntimeCodeArtifact({
        configType: 'FORM',
        configLabel: form.value.formName || form.value.formKey || '表单',
        source: 'DRAFT',
        snapshot: draftSnapshot
      }),
      published,
      dirty: hasUnsavedLocalChanges(),
      changed: diffInfo.value.changed === true
    })
  } catch (error) {
    console.error('生成表单最终代码失败:', error)
    showRequestError(error, error?.message || '生成表单最终代码失败')
  } finally {
    runtimeCodeLoading.value = false
  }
}

async function handleReleaseChanged() {
  await loadFormInfo()
  await loadRelatedContents()
  await loadDiff()
}

// 保存表单
async function handleSave() {
  if (saving.value || savingNode.value || gridResizeInProgress.value) return false
  if (!form.value.formName) {
    ElMessage.warning('请输入表单名称')
    return
  }
  if (!form.value.formKey) {
    ElMessage.warning('请输入表单标识')
    return
  }
  
  const eid = entityId || form.value.entityId
  if (!form.value.entityId && eid) {
    form.value.entityId = eid
  }

  if (!validateRendererForSave()) return
  try { validateRelatedContentDrafts() } catch (error) { ElMessage.warning(error.message); return false }
  if (!await validateFormActionsForPersistence({ requireEventBindings: false })) return

  const persistNodes = shouldSaveCurrentFormNodes()
  let orderedFields = []
  if (persistNodes) {
    try {
      for (const field of formFields.value) {
        const label =
          field.fieldLabel || field.fieldName || field.fieldCode || field.id
        validateNodeValidationRules(field)
        if (field.parentId) {
          const parent = nodeById(field.parentId)
          if (!isValidParentCandidate(parent, field)) {
            throw new Error(`“${label}”的父容器不兼容`)
          }
        } else if (!canPlaceFormNodeAtRoot(nodeTypeOf(field))
            || getSubtreeHeight(field.id) > FORM_NODE_MAX_DEPTH) {
          throw new Error(`“${label}”不能放在表单根节点`)
        }
      }
      orderedFields = orderFormNodesParentFirst(formFields.value)
    } catch (error) {
      ElMessage.warning(error.message || '表单节点父子关系无效')
      return
    }
  }
  
  saving.value = true
  let draftChanged = false
  try {
    let currentFormId
    if (form.value.id) {
      const updated = await patchFormMetadata(form.value.id, {
        expectedRevision: form.value.revision,
        formName: form.value.formName,
        description: form.value.description,
        layoutType: form.value.layoutType,
        isDefault: form.value.isDefault,
        status: form.value.status,
        // 渲染方式和组件版本由外层编辑面板保存，设计页只提交自身维护的配置。
        viewConfig: viewConfig.value
      })
      form.value = { ...form.value, ...updated }
      rememberPersistedFormButtonKeys()
      formActionPersistenceRevision.value += 1
      currentFormId = form.value.id
      draftChanged = true
    } else {
      currentFormId = await ensureFormMetadata()
      draftChanged = true
    }

    if (persistNodes) {
      for (const field of orderedFields) {
        if (isSystemEntity.value && field.fieldId) {
          field.isReadonly = 1
        }
        await ensureChildFormReleaseBinding(field)
        await ensureSubListBinding(field)
        await referenceListSettings.validateMappings(field)
        validateNodeDataSourceMappings(field)
      }
      await replaceFormNodes(
        currentFormId,
        form.value.revision,
        orderedFields.map(fieldToNodeEntity)
      )
      draftChanged = true
    }
    await loadFormInfo()
    await saveRelatedContentDrafts()
    if (persistNodes) {
      await loadFormFields()
    }
    await loadDiff()
    ElMessage.success('草稿保存成功，发布后运行时生效')
    return true
  } catch (e) {
    console.error('保存失败:', {
      message: e?.message,
      status: e?.status,
      errorCode: e?.errorCode,
      source: e?.source
    })
    if (draftChanged) {
      await refreshDraftStateAfterSaveFailure({ preserveNodes: true })
    }
    handleRevisionConflict(e)
  } finally {
    saving.value = false
  }
}

/**
 * 重新获取设计器依赖的完整草稿状态；撤销后不能只合并根表单，否则节点 revision 和本地指纹会失真。
 */
async function reloadFormDesignerData({ resetInteraction = false } = {}) {
  initializing.value = true
  const strict = resetInteraction
  let completed = false
  diffLoadSucceeded.value = false
  if (resetInteraction) {
    selectedField.value = null
    selectedRelatedKey.value = ''
    relatedContents.value = []
    relatedDraftState.reset([])
    currentEventField.value = null
    propertyDrawerVisible.value = false
    showEventConfig.value = false
    formBaseline.value = ''
    nodeBaselines.value = new Map()
    // 撤销或冲突后不再保留旧画布，避免重载失败时将旧内容再次写回。
    formFields.value = []
    formNodes.value = []
  }
  try {
    await loadFormInfo({ strict })
    await loadEntityInfo({ strict })
    await loadEntityFields({ strict })
    await loadFormFields({ strict })
    await loadRelatedContents({ strict })
    await loadDataSources({ strict })
    await loadExtensionDefinitions({ strict })
    await loadDiff({ strict })
    completed = true
  } finally {
    // 严格重载失败后保持阻塞，只允许用户刷新页面，不让不完整快照继续编辑。
    if (!strict || completed) initializing.value = false
  }
}

async function handleDiscardDraft() {
  if (discardDraftLoading.value || gridResizeInProgress.value || !canDiscardDraft.value) return
  try {
    await ElMessageBox.confirm(
      '撤销后将恢复到当前已发布配置。自上次发布以来所有已保存但未发布的修改，以及当前页面尚未保存的编辑，都会被覆盖且不可恢复。确定继续吗？',
      '撤销未发布修改',
      {
        type: 'warning',
        confirmButtonText: '确认撤销',
        cancelButtonText: '取消'
      }
    )
  } catch {
    return
  }
  if (discardDraftLoading.value || gridResizeInProgress.value || !canDiscardDraft.value) return

  discardDraftLoading.value = true
  let discardCommitted = false
  try {
    if (!serverCanDiscardDraft.value) {
      await reloadFormDesignerData({ resetInteraction: true })
      ElMessage.success('已撤销当前页面未保存的修改')
      return
    }
    const preconditions = buildUiConfigDraftDiscardRequest({
      revision: form.value.revision,
      diffLoadSucceeded: diffLoadSucceeded.value,
      diff: diffInfo.value,
      serverCanDiscardDraft: diffInfo.value.canDiscardDraft === true,
      activeReleaseId: form.value.activeReleaseId
    })
    await uiConfigDraftApi.discard('FORM', form.value.id, preconditions)
    discardCommitted = true
    await reloadFormDesignerData({ resetInteraction: true })
    if (diffInfo.value.changed) {
      ElMessage.warning('本地草稿已撤销，但当前仍存在依赖配置差异，请检查继承事件或引用配置')
      return
    }
    ElMessage.success('已撤销未发布修改，并恢复到当前已发布配置')
  } catch (error) {
    if (discardCommitted) {
      ElMessage.warning('撤销已完成，但页面重新加载失败，请手动刷新')
      return
    }
    if (isUiConfigDraftDiscardConflict(error)) {
      try {
        await reloadFormDesignerData({ resetInteraction: true })
      } catch {
        ElMessage.warning('配置状态已变化，但页面重新加载失败，请手动刷新')
        return
      }
      ElMessage.warning('草稿或发布状态已变化，已重新加载最新配置，请重新确认')
      return
    }
    showRequestError(error, error?.message || '撤销未发布修改失败')
  } finally {
    discardDraftLoading.value = false
  }
}

onMounted(async () => {
  await reloadFormDesignerData()
  openLinkedFormSettings()
})
</script>

<style scoped>
.help-text-setting {
  display: flex;
  flex-direction: column;
  gap: 8px;
  width: 100%;
}
.help-text-hint {
  margin: 0;
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.5;
}
.entity-form-design {
  /* 与列表设计共用父级可用高度，字段面板和画布各自滚动，标题栏保持可见。 */
  height: 100%;
  min-height: 0;
  min-width: 0;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  background-color: #f5f7fa;
}

.system-config-alert {
  flex: 0 0 auto;
  margin: 12px 16px 0;
}

.design-header {
  flex: 0 0 auto;
  min-height: 56px;
  padding: 0 20px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  border-bottom: 1px solid #dcdfe6;
  background-color: #fff;
}

.header-left {
  display: flex;
  align-items: center;
  min-width: 0;
  gap: 15px;
}

.header-left > .el-tag {
  flex-shrink: 0;
}

.header-right {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  flex-wrap: wrap;
  gap: 8px;
}

.header-right > .el-button {
  margin-left: 0;
}

.title {
  font-size: 16px;
  font-weight: 500;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.design-body {
  flex: 1;
  min-height: 0;
  display: flex;
  overflow: hidden;
}

/* 左侧字段面板 */
.field-panel {
  flex: 0 0 260px;
  min-height: 0;
  width: 260px;
  margin-top: 10px;
  border-right: 1px solid #dcdfe6;
  background-color: #fff;
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.field-search {
  padding: 12px;
  border-bottom: 1px solid #e4e7ed;
}

.field-list {
  flex: 1;
  overflow-y: auto;
  padding: 8px;
}

.field-item {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 10px 12px;
  margin-bottom: 6px;
  background-color: #fff;
  border-radius: 4px;
  cursor: pointer;
  transition: all 0.2s;
  border: 1px solid #e4e7ed;
}

.field-item:hover {
  border-color: #409eff;
  box-shadow: 0 2px 8px rgba(64, 158, 255, 0.15);
}

.field-item.disabled {
  opacity: 0.6;
  cursor: not-allowed;
  background-color: #f5f7fa;
}

.field-item.disabled:hover {
  border-color: #e4e7ed;
  box-shadow: none;
}

.mode-access-grid {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin-bottom: 12px;
}

.mode-access-row {
  display: grid;
  grid-template-columns: 64px 1fr 1fr;
  align-items: center;
  padding: 8px 10px;
  border: 1px solid #ebeef5;
  border-radius: 4px;
  background: #fafafa;
}

.mode-access-tip {
  color: #606266;
  font-size: 12px;
  line-height: 1.7;
}

.validation-rules-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  column-gap: 20px;
  align-items: start;
}

.validation-rules-grid :deep(.el-form-item__content) {
  min-width: 0;
}

.validation-rules-grid :deep(.el-input-number) {
  width: 100%;
}

/* 属性抽屉占半屏，窄屏时改单列，避免标签和正则编辑器挤压输入区域。 */
@media (max-width: 1100px) {
  .validation-rules-grid {
    grid-template-columns: minmax(0, 1fr);
  }
}

.regex-validation-editor {
  width: 100%;
}

.regex-pattern-row,
.regex-test-row {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
}

.regex-test-row {
  margin-top: 8px;
}

.regex-pattern-row :deep(.el-input),
.regex-test-row :deep(.el-input) {
  flex: 1;
  min-width: 0;
}

.regex-test-result {
  flex: 0 0 20px;
  font-size: 20px;
}

.regex-test-result.is-match {
  color: var(--el-color-success);
}

.regex-test-result.is-mismatch {
  color: var(--el-color-danger);
}

.regex-test-hint {
  margin-top: 6px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.5;
}

.field-info {
  flex: 1;
  min-width: 0;
}

.field-name {
  font-size: 13px;
  font-weight: 500;
  color: #303133;
}

.field-code {
  font-size: 11px;
  color: #909399;
}

.field-tags {
  display: flex;
  flex-direction: column;
  align-items: flex-end;
  gap: 2px;
  flex-shrink: 0;
}

.field-tags .el-tag {
  font-size: 10px;
  padding: 0 4px;
  height: 18px;
  line-height: 16px;
}

/* 中间画布 */
.canvas-panel {
  flex: 1;
  min-height: 0;
  min-width: 0;
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

.form-canvas-wrapper {
  flex: 1;
  min-height: 0;
  padding: 10px;
  overflow: auto;
  background-color: #f0f2f5;
}

.form-canvas {
  min-height: 400px;
  background-color: #fff;
  border-radius: 4px;
  padding: 30px;
  box-shadow: 0 2px 12px rgba(0, 0, 0, 0.1);
}

.form-drag-guide {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 8px 10px;
  margin-bottom: 14px;
  border-radius: 4px;
  color: var(--el-text-color-secondary);
  background: var(--el-fill-color-light);
  font-size: 12px;
}

/* 设计表单样式 */
.design-form {
  display: flex;
  flex-wrap: wrap;
  align-content: flex-start;
}

.empty-tip {
  padding: 80px 0;
}

.node-layout-settings {
  margin-top: 12px;
}

.property-form {
  padding: 16px;
}

.related-content-property-editor {
  font-size: var(--el-font-size-small);
}

/* 独立文本标题不继承控件尺寸，按抽屉的分组标题规格对齐。 */
.related-content-property-editor :deep(.rule-title),
.related-content-property-editor :deep(.flow-condition-group.depth-1 > .group-header > .group-title > span:first-child),
.related-content-property-editor :deep(.parameter-heading > strong),
.related-content-property-editor :deep(.relation-preview strong) {
  font-size: var(--el-font-size-base);
  line-height: 20px;
}

.component-type-row {
  display: flex;
  align-items: center;
  width: 100%;
  gap: 10px;
}

.component-type-row .el-select {
  flex: 1;
  min-width: 0;
}

.component-configuration {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 12px;
  max-height: 65dvh;
  overflow: auto;
  overscroll-behavior: contain;
}

.component-config-error {
  margin-top: 12px;
}

/* 抽屉挂载在 body 下；标题下方的外边距和内容顶部内边距分别减半。 */
:global(.node-property-drawer .el-drawer__header) {
  margin-bottom: 16px;
}

:global(.node-property-drawer .el-drawer__body) {
  display: flex;
  flex-direction: column;
  min-height: 0;
  padding-top: calc(var(--el-drawer-padding-primary, 20px) / 2);
  padding-bottom: 8px;
  overflow: hidden;
}

/* 内容填满标题和固定操作栏之间的剩余高度，避免预扣固定高度后留下大块空白。 */
.node-property-scrollbar {
  flex: 1;
  min-height: 0;
}

/* 滚动到内容边界时不继续带动外层页面，标题和页签始终保持原位。 */
.node-property-scrollbar :deep(.el-scrollbar__wrap) {
  overscroll-behavior-y: contain;
}

.node-property-heading {
  display: flex;
  flex: 1;
  min-width: 0;
  margin-right: 16px;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}

.node-property-heading-title {
  flex: 1;
  min-width: 0;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.node-property-actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  width: 100%;
}

.node-property-actions span {
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 18px;
  text-align: left;
}

.field-script-overview,
.field-script-overview__events {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.field-script-overview {
  gap: 12px;
  padding-bottom: 10px;
}

.field-script-overview__events {
  min-width: 0;
}

.field-script-overview__events :deep(.el-tag) {
  max-width: 100%;
  height: auto;
  line-height: 22px;
  white-space: normal;
  overflow-wrap: anywhere;
}

.field-script-overview__empty {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}

.node-settings-tabs {
  position: sticky;
  top: 0;
  z-index: 1;
  flex-shrink: 0;
  padding: 0 12px;
  background: var(--el-bg-color);
}

.node-settings-tabs :deep(.el-tabs__header) {
  margin-bottom: 0;
}

.node-settings-tabs :deep(.el-tabs__item) {
  min-width: 0;
  padding: 0 6px;
  font-size: 12px;
}

.node-settings-tabs :deep(.el-tabs__content) {
  display: none;
}

.checkbox-group {
  display: flex;
  align-items: center;
  flex-flow: row nowrap;
  gap: 24px;
}

.checkbox-group :deep(.el-checkbox) {
  margin-right: 0;
}

.interaction-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.uniqueness-scope-tip {
  margin-bottom: 14px;
}

.uniqueness-condition-editor,
.uniqueness-precheck-editor {
  margin-top: 14px;
  padding-top: 14px;
  border-top: 1px solid var(--el-border-color-lighter);
}

.uniqueness-subtitle {
  margin-bottom: 6px;
  color: var(--el-text-color-primary);
  font-size: 13px;
  font-weight: 600;
}

.uniqueness-condition-editor .form-tip {
  margin-bottom: 12px;
}

.uniqueness-unit {
  margin-left: 8px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}

.empty-property {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
}

@media (max-width: 1300px) {
  .design-header {
    padding: 10px 12px;
    align-items: flex-start;
    flex-wrap: wrap;
  }

  .header-left,
  .header-right {
    width: 100%;
  }

  .header-right {
    justify-content: flex-start;
  }

  .field-panel {
    flex-basis: 240px;
    width: 240px;
    min-width: 0;
    min-height: 0;
    margin-top: 6px;
  }

  .canvas-panel {
    min-height: 0;
    overflow: hidden;
  }

  .form-canvas-wrapper {
    min-height: 0;
    padding: 6px;
  }

  .form-canvas {
    padding: 16px;
  }
}

@media (max-width: 900px) {
  .design-body {
    flex-direction: column;
  }

  .field-panel {
    flex: 0 0 auto;
    width: 100%;
    min-height: 0;
    max-height: 340px;
    border-right: 0;
    border-bottom: 1px solid #dcdfe6;
  }

  .canvas-panel {
    flex: 1 1 auto;
    min-height: 0;
  }

}

/* 预览容器 */
.preview-container {
  padding: 20px;
  background-color: #f5f7fa;
  border-radius: 4px;
}
</style>
