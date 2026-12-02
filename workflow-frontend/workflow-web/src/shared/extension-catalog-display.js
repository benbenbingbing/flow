export function originLabel(value) {
  return {
    PLATFORM: '平台内置',
    COMMON: '通用扩展',
    EXAMPLE: '演示扩展',
    CUSTOM: '项目自定义',
    UNKNOWN: '暂无法识别'
  }[value] || value || '-'
}

export function statusLabel(value) {
  return {
    ACTIVE: '已启用',
    DISABLED: '已停用',
    DISCOVERED: '待纳管',
    MISSING: '实现缺失',
    BUILD_ONLY: '仅构建注册'
  }[value] || value || '-'
}

export function statusType(value) {
  return {
    ACTIVE: 'success',
    DISABLED: 'info',
    DISCOVERED: 'warning',
    MISSING: 'danger',
    BUILD_ONLY: 'info'
  }[value] || 'info'
}
