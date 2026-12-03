/** 按业务入口读取当前表单；所有定位信息仍由服务端重新鉴权。 */
export function createFormRuntimeApi(request) {
  return {
    getFormRuntimeRelease(id, runtimeContext = {}) {
      return request.get(`/entity-forms/${id}/runtime`, {
        params: { runtimeContext: JSON.stringify(runtimeContext) }
      })
    },
    precheckFormFieldUnique(formId, data) {
      return request.post(`/entity-form/${formId}/unique-precheck`, data, { silentError: true })
    },
    precheckFormField(formId, data, signal) {
      return request.post(`/entity-form/${formId}/field-precheck`, data, { silentError: true, signal })
    },
    getFormFieldPrecheckProviders() {
      return request.get('/entity-form/field-precheck-providers', { silentError: true })
    },
    getEntityFields(entityId) {
      return request.get(`/entity-form/entity/${entityId}/fields`)
    },
    /** 读取字段绑定的数据字典；保存值使用 itemCode，展示使用 itemLabel。 */
    getDictionaryItems(dictCode) {
      return request.get(`/system/dict/item/tree/code/${encodeURIComponent(dictCode)}`)
    },
    /** 选择器需要表状态来限制新选，也需要保留停用项供历史编码回显。 */
    getPickerDictionary(dictCode) {
      return request.get(`/system/dict/item/tree/code/${encodeURIComponent(dictCode)}`, { params: { view: 'picker' } })
    },
    getProgress(instanceId) {
      return request.get(`/process-instance/${encodeURIComponent(instanceId)}/progress`, {})
    },
    getProcessFormRuntime(instanceId, taskId) {
      return request.get(`/process-instance/${encodeURIComponent(instanceId)}/form-runtime`, { params: taskId ? { taskId } : {} })
    },
    getUserPage(params) {
      return request.get('/system/user/page', { params })
    },
    getEntityOptions(entityType, params) {
      return request.get(`/entity-selector/${encodeURIComponent(entityType)}`, { params })
    }
  }
}
