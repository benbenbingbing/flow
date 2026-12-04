/** 传递来源坐标。服务端核对入口配置和权限后才解析规则。 */
export function listScopeEntryOptions(source = {}) {
  const locator = source.listScopeEntry || source.runtimeContext?.listScopeEntry
  return locator ? { headers: { 'X-List-Scope-Entry': encodeURIComponent(JSON.stringify(locator)) } } : {}
}
