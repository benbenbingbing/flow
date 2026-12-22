import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { dirname, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

const root = resolve(dirname(fileURLToPath(import.meta.url)), '../../..')
const read = (path) => readFileSync(resolve(root, path), 'utf8')

test('进度页与审批历史将 AUTO_CLOSED 汇总按中性自动关闭展示', () => {
  const progress = read('src/views/ProcessProgress.vue')
  assert.match(progress, /node\.action === 'AUTO_CLOSED' \? 'info'/)
  assert.match(progress, /node\.action === 'AUTO_CLOSED' \? '自动关闭'/)
  assert.match(progress, /'AUTO_CLOSED': 'info'/)
  assert.match(progress, /<span \{\{ node\.comment \}\}<\/span>|node\.action === 'AUTO_CLOSED'[\s\S]*?\{\{ node\.comment \}\}/)

  const approvalHistory = read('src/views/entity/components/approval/EntityApprovalHistory.vue')
  assert.match(approvalHistory, /AUTO_CLOSED: '自动关闭'/)
  assert.match(approvalHistory, /item\.status === 'AUTO_CLOSED' \? 'info'/)
})

test('共享流程详情映射统一使用服务端聚合字段', () => {
  const composable = read('../packages/workflow-core/src/composables/useProcessDetail.js')
  assert.match(composable, /import \{ formatProcessHistoryItem \} from '\.\.\/shared\/process-progress\.js'/)
  assert.match(composable, /formatProcessHistoryItem\(node, startUserName\)/)

  const progress = read('../packages/workflow-core/src/shared/process-progress.js')
  assert.match(progress, /export function formatProcessHistoryItem/)
  assert.match(progress, /action === 'AUTO_CLOSED'/)
  assert.match(progress, /status: autoClosed \? 'AUTO_CLOSED' : node\?\.status/)
})
