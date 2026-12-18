import { safeParseConfig } from '@flow/workflow-core/config-runtime'

const HEADER_STYLE_KEYS = ['backgroundColor', 'textColor', 'bold', 'fontSize']
const HEX_COLOR = /^#(?:[0-9a-f]{3}|[0-9a-f]{6}|[0-9a-f]{8})$/i
const RGB_COLOR = /^rgba?\(\s*(\d{1,3})\s*,\s*(\d{1,3})\s*,\s*(\d{1,3})(?:\s*,\s*(?:0|1|0?\.\d+))?\s*\)$/i

/** 与后端校验保持一致，仅接受十六进制或 rgb/rgba 数字颜色，拒绝任意 CSS 片段。 */
export function isSafeListHeaderColor(value) {
  if (typeof value !== 'string') return false
  const color = value.trim()
  if (HEX_COLOR.test(color)) return true
  const match = color.match(RGB_COLOR)
  return Boolean(match) && match.slice(1, 4).every(channel => Number(channel) <= 255)
}

/** 规范化列头样式覆盖对象，只保留运行时会消费的属性，空值不保留。 */
export function sanitizeListHeaderStyle(style) {
  if (!style || typeof style !== 'object' || Array.isArray(style)) return {}
  const result = {}
  for (const key of HEADER_STYLE_KEYS) {
    const value = style[key]
    if (key === 'bold') {
      if (typeof value === 'boolean') result.bold = value
    } else if (key === 'fontSize') {
      const size = Number(value)
      if (Number.isInteger(size) && size >= 12 && size <= 24) result.fontSize = size
    } else if (isSafeListHeaderColor(value)) {
      result[key] = value.trim()
    }
  }
  return result
}

/** 合并全局与列级列头样式，列级属性覆盖全局，未设置的属性保持继承。 */
export function mergeListHeaderStyle(globalStyle, columnStyle) {
  return {
    ...sanitizeListHeaderStyle(globalStyle),
    ...sanitizeListHeaderStyle(columnStyle)
  }
}

/** 转换为 Element Plus header-cell-style 接受的样式对象。 */
export function resolveListHeaderCellStyle(globalStyle, columnStyle) {
  const merged = mergeListHeaderStyle(globalStyle, columnStyle)
  const css = {}
  if (merged.backgroundColor) css.backgroundColor = merged.backgroundColor
  if (merged.textColor) css.color = merged.textColor
  if (typeof merged.bold === 'boolean') css.fontWeight = merged.bold ? '700' : '400'
  if (merged.fontSize) css.fontSize = `${merged.fontSize}px`
  return css
}

/**
 * 解析列头说明：列级 headerTooltip 优先，其次使用运行时已解析文本；
 * 不继承实体字段帮助说明，未配置时返回空串（表头不显示提示）。
 */
export function resolveListHeaderTooltip(field) {
  const columnConfig = field?.columnConfig && typeof field.columnConfig === 'object'
    ? field.columnConfig
    : safeParseConfig(field?.columnConfig)
  const override = columnConfig?.headerTooltip
  if (typeof override === 'string' && override.trim()) return override.trim()
  if (typeof field?.resolvedHeaderTooltip === 'string' && field.resolvedHeaderTooltip.trim()) {
    return field.resolvedHeaderTooltip.trim()
  }
  return ''
}
