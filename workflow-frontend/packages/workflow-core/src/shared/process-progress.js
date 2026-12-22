/**
 * 节点可能在回退后再次激活，因此历史完成记录不能覆盖当前活跃状态。
 * PC 和移动端统一采用 active > terminated > completed > pending；兼容节点 ID 与节点对象。
 */
export function getProcessNodeStatus(progress, nodeId) {
  const contains = key => (progress?.[key] || []).some(node =>
    String(typeof node === 'object' ? node?.nodeId || node?.id : node) === String(nodeId))
  if (contains('activeNodes')) return 'active'
  if (contains('terminatedNodes') || contains('cancelledNodes')) return 'terminated'
  if (contains('completedNodes')) return 'completed'
  return 'pending'
}

/**
 * 将后端节点历史转换为审批时间线条目。
 * 多实例提前结束产生的 MI_END 已由服务端聚合为 AUTO_CLOSED 汇总条目，
 * 这里统一使用中性样式和“自动关闭”状态，不按取消或真实审批展示。
 */
export function formatProcessHistoryItem(node, startUserName = '') {
  const autoClosed = node?.action === 'AUTO_CLOSED' || node?.autoClosed === true
  const isStartNode = node?.nodeId?.toLowerCase().includes('start') || node?.nodeName === '开始'
  let actionText = ''
  if (node?.actionLabel) actionText = node.actionLabel
  else if (node?.action === 'APPROVED') actionText = '通过'
  else if (node?.action === 'REJECTED') actionText = '驳回'
  else if (node?.action === 'TRANSFERRED') actionText = '转办'
  else if (node?.action === 'TERMINATED') actionText = '终止'
  else if (node?.action === 'WITHDRAWN') actionText = '撤回'
  else if (node?.action === 'AUTO_CLOSED') actionText = '自动关闭'
  else if (node?.action === 'CANCELLED' || node?.status === 'CANCELLED') actionText = '已取消'
  else if (node?.action === 'COMPLETED') actionText = '完成'
  else if (node?.action) actionText = node.action
  else if (node?.status === 'COMPLETED') actionText = '完成'
  else if (node?.status === 'TERMINATED') actionText = '终止'
  else actionText = '进行中'

  const commentText = node?.comment ? `（${node.comment}）` : ''
  return {
    title: node?.nodeName || node?.nodeId,
    description: autoClosed
      ? (node.comment || actionText)
      : isStartNode
        ? `发起人: ${node.assigneeName || node.assignee || startUserName}`
        : (node.assignee
            ? `执行人: ${node.assigneeName || node.assignee} ${actionText}${commentText}`
            : `${actionText}${commentText}`),
    time: node?.endTime || node?.startTime,
    type: autoClosed ? 'info'
      : (['TRANSFERRED', 'RETURNED'].includes(node?.action) || node?.needsRework ? 'warning'
        : (['TERMINATED', 'CANCELLED'].includes(node?.status) ? 'danger'
          : node?.status === 'WITHDRAWN' ? 'warning'
            : (node?.status === 'COMPLETED' ? 'success' : 'primary'))),
    status: autoClosed ? 'AUTO_CLOSED' : node?.status,
    action: node?.action
  }
}

/** 流程图与执行历史共用耗时格式；空耗时沿用既有占位展示。 */
export function formatProcessDuration(ms) {
  if (!ms) return '-'
  const seconds = Math.floor(ms / 1000), minutes = Math.floor(seconds / 60)
  const hours = Math.floor(minutes / 60), days = Math.floor(hours / 24)
  if (days > 0) return `${days}天${hours % 24}小时`
  if (hours > 0) return `${hours}小时${minutes % 60}分钟`
  if (minutes > 0) return `${minutes}分钟${seconds % 60}秒`
  return `${seconds}秒`
}
