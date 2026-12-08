import { updateBpmnExtensionProperty } from './bpmnExtensionProperties.js'

const registeredStacks = new WeakSet()

/** 为当前节点建立独立表单。实体绑定只从已保存配置恢复，供历史节点继续使用原记录。 */
export function readCalledProcessConfig(businessObject, rawConfig) {
  const defaults = {
    calledElement: businessObject?.calledElement || '', callActivityType: 'bpmn',
    inputParameters: '', outputParameters: '', businessKey: ''
  }
  return { ...defaults, ...(rawConfig ? JSON.parse(rawConfig) : {}) }
}

/** 识别旧案例配置，提示重新选择流程，避免把案例 Key 当成 BPMN 流程 Key 保存。 */
export function isLegacyCaseCall(config) {
  return String(config.callActivityType).toLowerCase() === 'cmmn'
}

/** 校验调用标识。历史实体绑定仍按后端约定校验，只接受父流程变量或 Map 路径。 */
export function validateCalledProcessConfig(config) {
  if (isLegacyCaseCall(config)) return '请重新选择已发布的 BPMN 流程'
  if (!config.calledElement?.trim()) return '请选择要调用的已有流程'
  if (config.entityBinding !== 'existing') return ''
  if (config.callActivityType !== 'bpmn') return '关联实体记录仅支持 BPMN 流程'
  let path = String(config.entityRecordId || '').trim()
  if (path.startsWith('${') && path.endsWith('}')) path = path.slice(2, -1).trim()
  if (!/^[A-Za-z_][A-Za-z0-9_]*(\.[A-Za-z_][A-Za-z0-9_]*)*$/.test(path)) {
    return '历史子流程绑定的记录来源无效'
  }
  return ''
}

/**
 * 以单个命令将内嵌子流程替换为调用活动，保留外围连线、ID 和已有节点配置。
 * 内部节点由 bpmn-js 替换规则移除；整次操作可撤销，避免保存半转换的模型。
 */
export function replaceWithCalledProcess(modeler, element, config) {
  const stack = modeler.get('commandStack')
  const command = 'workflow.replaceWithCalledProcess'
  if (!registeredStacks.has(stack)) {
    stack.registerHandler(command, class {
      preExecute(context) {
        const id = context.element.id
        const replacement = modeler.get('bpmnReplace').replaceElement(context.element, { type: 'bpmn:CallActivity' })
        modeler.get('modeling').updateProperties(replacement, { id, calledElement: context.config.calledElement })
        updateBpmnExtensionProperty(replacement, modeler.get('moddle'), modeler.get('modeling'),
          'callConfig', JSON.stringify(context.config))
        context.replacement = replacement
      }
      execute() { }
      revert() { }
    })
    registeredStacks.add(stack)
  }
  const context = { element, config }
  stack.execute(command, context)
  return context.replacement
}
