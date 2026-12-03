import { CustomValidator } from '@flow/workflow-core/extensions/contracts/validation'
import { evaluateCrossField } from '@flow/workflow-core/form-cross-field-validation'

export class CompareFieldsValidator extends CustomValidator {
  /** 使用表单宿主投影的字段类型和条件上下文，沿用原比较规则的精度和空值处理。 */
  validate(_value, context) {
    const result = evaluateCrossField(context.field, context.formData, context.fields, context.fieldState)
    return result.error ? { valid: false, message: result.error.message } : true
  }
}
