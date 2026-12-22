/**
 * 待办优先级统一口径：普通(20) / 高(60) / 紧急(90)。
 * 首页标签、筛选选项和节点配置共用这里的数值与阈值，避免前后端阈值漂移。
 * 历史任务未配置优先级时使用 Flowable 默认值 50，按新阈值自然归入“普通”。
 */
export const TASK_PRIORITY_VALUES = Object.freeze({
  NORMAL: 20,
  HIGH: 60,
  URGENT: 90
})

export const DEFAULT_TASK_PRIORITY = TASK_PRIORITY_VALUES.NORMAL

export const TASK_PRIORITY_LEVELS = Object.freeze([
  Object.freeze({ value: TASK_PRIORITY_VALUES.NORMAL, code: 'NORMAL', label: '普通', tagType: 'info' }),
  Object.freeze({ value: TASK_PRIORITY_VALUES.HIGH, code: 'HIGH', label: '高', tagType: 'warning' }),
  Object.freeze({ value: TASK_PRIORITY_VALUES.URGENT, code: 'URGENT', label: '紧急', tagType: 'danger' })
])

export const TASK_PRIORITY_OPTIONS = Object.freeze(
  TASK_PRIORITY_LEVELS.map(level => Object.freeze({ label: level.label, value: level.value }))
)

export const TASK_PRIORITY_FILTER_OPTIONS = Object.freeze(
  TASK_PRIORITY_LEVELS.map(level => Object.freeze({ label: level.label, value: level.code }))
)

const SUPPORTED_PRIORITY_VALUES = new Set(TASK_PRIORITY_LEVELS.map(level => level.value))

/**
 * 把数值解析为展示档位。80 以上为紧急、60-79 为高、60 以下为普通。
 * 用于首页展示与筛选提示，筛选 SQL 使用同一组边界。
 */
export function resolveTaskPriorityLevel(value) {
  const numeric = Number(value)
  if (Number.isFinite(numeric) && numeric >= 80) return TASK_PRIORITY_LEVELS[2]
  if (Number.isFinite(numeric) && numeric >= 60) return TASK_PRIORITY_LEVELS[1]
  return TASK_PRIORITY_LEVELS[0]
}

export function taskPriorityLabel(value) {
  return resolveTaskPriorityLevel(value).label
}

export function taskPriorityTagType(value) {
  return resolveTaskPriorityLevel(value).tagType
}

/** 节点与流程配置只允许标准三档，非法或缺失返回 null 交由调用方走继承兜底。 */
export function normalizeTaskPriorityValue(value) {
  if (value === null || value === undefined || value === '') return null
  const numeric = Number(value)
  return SUPPORTED_PRIORITY_VALUES.has(numeric) ? numeric : null
}

/**
 * 解析节点上已有的 flowable:priority，用于节点配置回显。
 * 标准三档原样返回；历史或外部写入的 0-100 数值按展示档位归并到标准档（如 50→普通、70→高、85→紧急），
 * 避免因为不认识旧值而误显示成“继承”并在保存时被悄悄清除。空值或非法值返回 null 表示继承。
 */
export function resolveNodePriorityConfigValue(value) {
  if (value === null || value === undefined) return null
  const text = String(value).trim()
  if (text === '') return null
  const exact = normalizeTaskPriorityValue(text)
  if (exact !== null) return exact
  const numeric = Number(text)
  if (!Number.isFinite(numeric) || numeric < 0 || numeric > 100) return null
  return resolveTaskPriorityLevel(numeric).value
}
