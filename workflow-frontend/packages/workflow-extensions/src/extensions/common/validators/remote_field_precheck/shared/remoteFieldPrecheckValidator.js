import { CustomValidator } from '@flow/workflow-core/extensions/contracts/validation'

export class RemoteFieldPrecheckValidator extends CustomValidator {
  /** 只提交设计器选中的关联字段，保留显式清空和未加载的区别。服务端按发布绑定选择实现。 */
  validate(value, context) {
    if (context.trigger === 'SUBMIT') return true
    if (!context.precheck) throw new Error('当前表单未接入字段预检服务')
    const fields = context.params.fieldCodes || []
    const formData = Object.fromEntries(fields
      .filter(code => Object.hasOwn(context.formData, code))
      .map(code => [code, context.formData[code]]))
    return context.precheck({ fieldCode: context.fieldCode, trigger: context.trigger, value, formData }, context.signal)
  }
}
