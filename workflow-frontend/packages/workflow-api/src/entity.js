import { listScopeEntryOptions } from './listScopeEntry.js'

/** 普通数据 API 用同一业务来源对象定位权限；浏览器不再指定发布版本。 */
function runtimeConfigContext(source = {}) {
  const runtimeContext = { ...(source.runtimeContext || {}) }
  if (source.compositionContext) runtimeContext.compositionContext = source.compositionContext
  return { configHash: source.configHash || undefined, runtimeContext }
}


/** 为指定 transport 创建接口集合，不在包内持有应用单例。 */
export function createEntityApi(request) {

/**
 * 实体定义管理API
 */
const entityApi = {
  /**
   * 获取实体定义分页列表
   */
  getList(params = {}) {
    return request.get('/entity', { params })
  },

  /**
   * 获取实体选择器使用的轻量分页选项。
   */
  getOptions(params = {}) {
    return request.get('/entity/options', { params })
  },

  /**
   * 批量解析已保存的实体 ID 或编码，用于分页选择器回显。
   */
  resolveOptions(data = {}) {
    return request.post('/entity/options/resolve', data)
  },

  /**
   * 根据ID获取实体定义
   */
  getById(id) {
    return request.get(`/entity/${id}`)
  },

  /**
   * 根据编码获取实体定义
   */
  getByCode(code, runtimeContext = {}) {
    return request.get(`/entity/code/${code}`, {
      params: {
        runtimeContext,
        compositionContext:
          runtimeContext.compositionContext || undefined
      }
    })
  },

  /**
   * 创建实体定义
   */
  create(data) {
    return request.post('/entity', data)
  },

  /**
   * 更新实体定义
   */
  update(id, data) {
    return request.post(`/entity/${id}/update`, data)
  },

  /**
   * 新增单个实体字段，不提交其他字段草稿。
   */
  createField(entityId, data) {
    return request.post(`/entity/${entityId}/fields`, data)
  },

  /**
   * 更新单个实体字段，不提交其他字段草稿。
   */
  updateField(entityId, fieldId, data) {
    return request.post(`/entity/${entityId}/fields/${fieldId}/update`, data)
  },

  /**
   * 立即删除指定的未发布业务字段。
   */
  deleteField(entityId, fieldId) {
    return request.post(`/entity/${entityId}/fields/${fieldId}/delete`)
  },

  /**
   * 删除实体定义
   */
  delete(id) {
    return request.post(`/entity/${id}/delete`)
  },

  /**
   * 发布实体定义
   */
  publish(id, data = {}) {
    return request.post(`/entity/${id}/publish`, data)
  },

  bindWorkflow(entityId, processDefinitionId) {
    return request.post(`/entity/${entityId}/workflow-binding/update`, { processDefinitionId })
  },

  unbindWorkflow(entityId) {
    return request.post(`/entity/${entityId}/workflow-binding/delete`)
  },

  updateLifecycleMode(entityId, lifecycleMode) {
    return request.post(`/entity/${entityId}/lifecycle-mode`, { lifecycleMode })
  },

  /**
   * 获取实体的表单列表
   */
  getEntityForms(entityId) {
    return request.get(`/entity-form/entity/${entityId}`)
  },

  /**
   * 保存实体表单配置
   */
  saveEntityForm(entityId, data) {
    return request.post('/entity-form', data)
  },

  /**
   * 获取表单字段
   */
  getFormFields(formId) {
    return request.get(`/entity-form/${formId}/fields`)
  }
}

/**
 * 实体数据管理API
 */
const entityDataApi = {
  /**
   * 获取某实体的所有数据
   */
  getList(entityCode, params = {}) {
    return request.get(`/entity-data/entity/${entityCode}`, { params })
  },

  /**
   * 获取某实体的数据列表（带列表配置扩展字段）
   */
  getListWithConfig(entityCode, listKey, params = {}) {
    const queryParams = { ...params }
    if (listKey) queryParams.listKey = listKey
    return request.get(`/entity-data/entity/${entityCode}/list-with-config`, { params: queryParams })
  },

  /**
   * 根据ID获取数据
   */
  getById(id) {
    return request.get(`/entity-data/${id}`)
  },

  /**
   * 获取实体数据详情
   */
  getDetail(
    entityCode,
    id,
    listKey,
    formId,
    releaseContext = {},
    formReleaseContext = {}
  ) {
    const params = {
      ...runtimeConfigContext(releaseContext),
      formConfigHash: formReleaseContext.configHash,
      runtimeContext: { ...runtimeConfigContext(releaseContext).runtimeContext, ...runtimeConfigContext(formReleaseContext).runtimeContext },
      // 关联内容的非根实体必须携带来源路径，交给服务端重新核实。
      // 这是 Flow 共享详情 API 的可选上下文，不是 Embed 专用分支。
      compositionContext:
        formReleaseContext.compositionContext
        || releaseContext.compositionContext
        || undefined
    }
    if (listKey) params.listKey = listKey
    if (formId) params.formId = formId
    return request.post(`/entity-data/entity/${entityCode}/detail/${id}/load`, {}, {
      ...listScopeEntryOptions(releaseContext),
      params
    })
  },

  /**
   * 保存数据
   * @param data 数据对象
   * @param startProcess 是否同时发起流程
   */
  save(data, startProcess = false, releaseContext = {}) {
    return request.post('/entity-data', {
      ...data,
      startProcess,
      listConfigHash:
        releaseContext.configHash,
      formConfigHash: data.formConfigHash,
      runtimeContext: { ...runtimeConfigContext(releaseContext).runtimeContext, ...(data.runtimeContext || {}), ...(data.compositionContext ? { compositionContext: data.compositionContext } : {}) }
    })
  },

  /**
   * 更新数据
   */
  update(entityCode, id, data, startProcess = false, listKey, releaseContext = {}) {
    return request.post(`/entity-data/entity/${entityCode}/detail/${id}/update`,
      { ...data, startProcess },
      {
        ...listScopeEntryOptions(releaseContext),
        params: {
          ...(listKey ? { listKey } : {}),
          ...runtimeConfigContext(releaseContext)
        }
      }
    )
  },

  /**
   * 删除数据
   */
  delete(entityCode, id, listKey, releaseContext = {}) {
    return request.post(
      `/entity-data/entity/${entityCode}/detail/${id}/delete`,
      {},
      {
        ...listScopeEntryOptions(releaseContext),
        params: {
          ...(listKey ? { listKey } : {}),
          ...runtimeConfigContext(releaseContext)
        }
      }
    )
  },

  batchDelete(entityCode, ids, listKey, releaseContext = {}) {
    return request.post(`/entity-data/entity/${entityCode}/batch-delete`, {
      ids,
      listKey,
      ...releaseContext
    }, listScopeEntryOptions(releaseContext))
  },

  /**
   * 导出实体数据（选中或全部）
   */
  exportData(entityCode, data) {
    return request.post(`/entity-data/entity/${entityCode}/export`, data, {
      ...listScopeEntryOptions(data),
      responseType: 'blob'
    })
  }
}

return { entityApi, entityDataApi }
}
