import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'

const testDir = path.dirname(fileURLToPath(import.meta.url))
const projectDir = path.resolve(testDir, '../src/extensions')
const repositoryDir = path.resolve(testDir, '../../../..')
const bootstrapSource = readFileSync(
  path.join(
    repositoryDir,
    'workflow-server/biz-modules/biz-project/tools/'
      + 'real-project-extension-acceptance.mjs'
  ),
  'utf8'
)

const expectedComponents = [
  'forms/ProjectExtensionAcceptanceForm/pc/ProjectExtensionAcceptanceForm.vue',
  'lists/ProjectAcceptanceBoardList/pc/ProjectAcceptanceBoardList.vue',
  'fields/project_acceptance_score/pc/ProjectAcceptanceScoreField.vue',
  'fields/project_acceptance_level/pc/ProjectAcceptanceLevelField.vue',
  'fields/ProjectAcceptanceSummaryNode/pc/ProjectAcceptanceSummaryField.vue',
  'list-cells/ProjectAcceptanceScoreCell/pc/ProjectAcceptanceScoreCell.vue',
  'list-buttons/ProjectAcceptanceInspectButton/pc/ProjectAcceptanceInspectButton.vue',
  'action-conditions/PROJECT-CUSTOM_CONDITION/pc/ProjectAcceptanceRuleCondition.vue'
]

expectedComponents.forEach(relativePath => {
  const source = readFileSync(
    path.join(projectDir, relativePath),
    'utf8'
  )
  assert.ok(
    source.includes('ProjectExtensionAcceptance')
      || source.includes('project-acceptance')
      || source.includes('acceptance-')
      || source.includes('PROJECT:CUSTOM_CONDITION'),
    `${relativePath} 缺少验收扩展标记`
  )
})

const inspectButtonSource = readFileSync(
  path.join(projectDir, 'list-buttons/ProjectAcceptanceInspectButton/pc/ProjectAcceptanceInspectButton.vue'),
  'utf8'
)
assert.match(inspectButtonSource, /:disabled="disabled"/)
assert.match(inspectButtonSource, /if \(props\.disabled\)/)

const scoreFieldSource = readFileSync(
  path.join(
    projectDir,
    'fields/project_acceptance_score/pc/ProjectAcceptanceScoreField.vue'
  ),
  'utf8'
)
assert.ok(
  scoreFieldSource.includes("'FIELD_BUTTON_CLICK'"),
  '自定义评分字段缺少 FIELD_BUTTON_CLICK 运行时调用'
)
assert.ok(
  scoreFieldSource.includes('getFormId(form)'),
  '自定义评分字段必须兼容流程任务中的 formId'
)

const levelFieldSource = readFileSync(
  path.join(
    projectDir,
    'fields/project_acceptance_level/pc/ProjectAcceptanceLevelField.vue'
  ),
  'utf8'
)
;['FIELD_OPTIONS', 'FIELD_DEFAULT'].forEach(usage => {
  assert.ok(
    levelFieldSource.includes(`'${usage}'`),
    `复核级别字段缺少 ${usage} 运行时调用`
  )
})
assert.ok(
  levelFieldSource.includes('getFormId(props.context?.form)'),
  '复核级别字段必须兼容流程任务中的 formId'
)

const expectedFormActionContracts = [
  "key: 'acceptance_form_log'",
  "placement: 'FOOTER'",
  "key: 'acceptance_inline_log'",
  "placement: 'ACTION_SLOT'",
  "nodeKey: 'acceptance_inline_actions'",
  "targetKey: 'acceptance_form_log'",
  "targetKey: 'acceptance_inline_log'",
  "eventCode: 'FIELD_BUTTON_CLICK'",
  "componentType: 'project_acceptance_level'",
  "relationKey: 'projectCustomRelation'",
  "customComponent: 'PROJECT_CUSTOM_LIST_SCHEMA'",
  "providerSchema.viewConfig?.projectCustomSchema",
  "rows(schemaPage)",
  "item.nodeType === 'ACTION_SLOT'",
  "fullFormBindings[usage]?.extensionId",
  "processActions.length"
]

expectedFormActionContracts.forEach(contract => {
  assert.ok(
    bootstrapSource.includes(contract),
    `验收初始化脚本缺少表单动作契约 ${contract}`
  )
})

console.log('project acceptance extensions structural tests passed')
