export const LIST_DEFAULT_SORT_LIMIT = 3

/** 规范化默认排序数组：只保留已选字段的合法项，去重并按最多 3 项截断。 */
export function normalizeListDefaultSorts(raw) {
  if (!Array.isArray(raw)) return []
  const seen = new Set()
  const result = []
  for (const item of raw) {
    const field = typeof item?.field === 'string' ? item.field.trim() : ''
    if (!field) continue
    const key = field.toLowerCase()
    if (seen.has(key)) continue
    seen.add(key)
    result.push({
      field,
      direction: String(item?.direction || '').toUpperCase() === 'DESC' ? 'DESC' : 'ASC'
    })
    if (result.length >= LIST_DEFAULT_SORT_LIMIT) break
  }
  return result
}

/** 调整默认排序项优先级；越界时保持原顺序。 */
export function moveListDefaultSort(raw, index, delta) {
  const sorts = normalizeListDefaultSorts(raw)
  const target = index + delta
  if (index < 0 || index >= sorts.length || target < 0 || target >= sorts.length) return sorts
  const [item] = sorts.splice(index, 1)
  sorts.splice(target, 0, item)
  return sorts
}
