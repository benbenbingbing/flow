import test from 'node:test'
import assert from 'node:assert/strict'
import {
  DEFAULT_TASK_PRIORITY,
  TASK_PRIORITY_VALUES,
  normalizeTaskPriorityValue,
  resolveNodePriorityConfigValue,
  resolveTaskPriorityLevel,
  taskPriorityLabel,
  taskPriorityTagType
} from '../task-priority.js'

test('优先级三档标准值与默认值保持一致', () => {
  assert.deepEqual(TASK_PRIORITY_VALUES, { NORMAL: 20, HIGH: 60, URGENT: 90 })
  assert.equal(DEFAULT_TASK_PRIORITY, 20)
})

test('阈值分段为 80 紧急、60 高、其余普通', () => {
  assert.equal(taskPriorityLabel(90), '紧急')
  assert.equal(taskPriorityLabel(80), '紧急')
  assert.equal(taskPriorityLabel(60), '高')
  assert.equal(taskPriorityLabel(50), '普通')
  assert.equal(taskPriorityLabel(0), '普通')
  assert.equal(resolveTaskPriorityLevel(79).code, 'HIGH')
  assert.equal(taskPriorityTagType(60), 'warning')
})

test('节点与流程配置只接受标准三档', () => {
  assert.equal(normalizeTaskPriorityValue('60'), 60)
  assert.equal(normalizeTaskPriorityValue(20), 20)
  assert.equal(normalizeTaskPriorityValue(50), null)
  assert.equal(normalizeTaskPriorityValue(''), null)
  assert.equal(normalizeTaskPriorityValue(null), null)
})

test('节点回显把历史数值归并到标准档位，空值才表示继承', () => {
  assert.equal(resolveNodePriorityConfigValue('60'), 60)
  assert.equal(resolveNodePriorityConfigValue(20), 20)
  // 50 展示为普通，归并到 20；70/85 分别归并到高/紧急，避免误显示为继承。
  assert.equal(resolveNodePriorityConfigValue(50), 20)
  assert.equal(resolveNodePriorityConfigValue('70'), 60)
  assert.equal(resolveNodePriorityConfigValue(85), 90)
  assert.equal(resolveNodePriorityConfigValue(''), null)
  assert.equal(resolveNodePriorityConfigValue(undefined), null)
  assert.equal(resolveNodePriorityConfigValue('urgent'), null)
  assert.equal(resolveNodePriorityConfigValue(120), null)
})
