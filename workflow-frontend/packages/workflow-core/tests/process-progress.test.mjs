import test from 'node:test'
import assert from 'node:assert/strict'
import { formatProcessHistoryItem, getProcessNodeStatus } from '../src/shared/process-progress.js'

test('MI_END 聚合汇总以中性样式展示，不渲染为取消或真实审批', () => {
  const item = formatProcessHistoryItem({
    nodeId: 'review',
    nodeName: '测试经理审批',
    status: 'COMPLETED',
    action: 'AUTO_CLOSED',
    actionLabel: '自动关闭',
    comment: '其余 2 个并行任务自动取消（节点已完成）',
    autoClosed: true,
    autoClosedCount: 2,
    startTime: '2026-12-18 15:02:00',
    endTime: '2026-12-18 15:02:00'
  })
  assert.equal(item.title, '测试经理审批')
  assert.equal(item.description, '其余 2 个并行任务自动取消（节点已完成）')
  assert.equal(item.type, 'info')
  assert.equal(item.status, 'AUTO_CLOSED')
  assert.equal(item.action, 'AUTO_CLOSED')
  assert.equal(item.time, '2026-12-18 15:02:00')
})

test('真实审批记录与发起记录的描述保持原有格式', () => {
  const approved = formatProcessHistoryItem({
    nodeId: 'review',
    nodeName: '测试经理审批',
    status: 'COMPLETED',
    action: 'REJECTED',
    actionLabel: '驳回',
    assignee: 'u1',
    assigneeName: '杨辉',
    comment: '不同意',
    endTime: '2026-12-18 15:02:00'
  })
  assert.equal(approved.description, '执行人: 杨辉 驳回（不同意）')
  assert.equal(approved.type, 'success')
  assert.equal(approved.status, 'COMPLETED')

  const start = formatProcessHistoryItem({
    nodeId: 'startEvent1',
    nodeName: '开始',
    status: 'COMPLETED',
    assignee: 'u0',
    assigneeName: '发起人甲',
    startTime: '2026-12-18 15:00:00'
  }, '回退发起人')
  assert.equal(start.description, '发起人: 发起人甲')
  assert.equal(start.type, 'success')
})

test('真实撤回取消仍按危险样式展示，节点状态优先级不变', () => {
  const cancelled = formatProcessHistoryItem({
    nodeId: 'review',
    nodeName: '测试经理审批',
    status: 'CANCELLED',
    action: 'CANCELLED',
    actionLabel: '已取消'
  })
  assert.equal(cancelled.type, 'danger')
  assert.equal(cancelled.status, 'CANCELLED')

  assert.equal(getProcessNodeStatus({ completedNodes: ['review'], cancelledNodes: [], terminatedNodes: [] }, 'review'), 'completed')
  assert.equal(getProcessNodeStatus({ completedNodes: ['review'], activeNodes: ['review'] }, 'review'), 'active')
  assert.equal(getProcessNodeStatus({ completedNodes: ['review'], terminatedNodes: ['other'] }, 'review'), 'completed')
  assert.equal(getProcessNodeStatus({ completedNodes: [], terminatedNodes: ['review'] }, 'review'), 'terminated')
})
