import test from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { dirname, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'

const root = resolve(dirname(fileURLToPath(import.meta.url)), '../../..')
const read = (path) => readFileSync(resolve(root, path), 'utf8')

test('表单预览组件在 auto 高度下不再产生内层滚动容器', () => {
  const preview = read('src/components/FormPreviewLinkage.vue')
  assert.match(
    preview,
    /if \(!props\.height \|\| props\.height === 'auto'\) return \{\}/,
    'auto/空高度必须跳过固定高度与内层 overflowY: auto'
  )
  assert.match(
    preview,
    /return \{\s*height: props\.height,\s*overflowY: 'auto'\s*\}/,
    '显式高度（默认 70vh）仍保留内置滚动，避免影响已有独立预览场景'
  )
})

test('审批弹窗表单交给页签内容区滚动，避免两条纵向滚动条', () => {
  const basicInfo = read('src/views/entity/components/approval/EntityApprovalBasicInfo.vue')
  const previewCall = basicInfo.match(/<FormPreviewLinkage[\s\S]*?\/>/)?.[0] || ''
  assert.ok(previewCall.includes('height="auto"'), '审批表单必须声明自适应高度')
  assert.doesNotMatch(previewCall, /:height=/, '审批表单不得再传入固定高度')

  const dialog = read('src/views/entity/components/approval/EntityApprovalDialog.vue')
  assert.match(
    dialog,
    /\.approval-tabs :deep\(\.el-tabs__content\) \{\s*flex: 1;\s*overflow-y: auto;\s*min-height: 0;\s*\}/,
    '审批弹窗保留页签内容区作为唯一纵向滚动容器'
  )
})

test('实体表单弹窗关闭内层滚动并由页签内容区或表单容器统一滚动', () => {
  const fields = read('src/views/entity/components/EntityDataFormFields.vue')
  const previewCall = fields.match(/<FormPreviewLinkage[\s\S]*?\/>/)?.[0] || ''
  assert.ok(previewCall.includes('height="auto"'), '实体表单字段必须声明自适应高度')

  const dialog = read('src/views/entity/components/EntityDataFormDialog.vue')
  assert.match(
    dialog,
    /:class="\{ 'form-opening-body--scroll': !showOuterTabs \}"/,
    '无外层页签时必须让表单容器承担唯一滚动'
  )
  assert.match(
    dialog,
    /\.form-opening-body--scroll \{\s*overflow-y: auto;\s*\}/,
    '无外层页签的表单容器必须可纵向滚动'
  )
  assert.match(
    dialog,
    /\.form-dialog-tabs :deep\(\.el-tabs__content\) \{\s*flex: 1;\s*overflow-y: auto;\s*min-height: 0;\s*\}/,
    '有外层页签时保持页签内容区单一滚动'
  )
})

test('已使用自适应高度的关联内容场景保持不回退', () => {
  const runtime = read('src/components/related-content/RelatedContentRuntime.vue')
  assert.ok(runtime.includes("height: 'auto'"))
  const designPreview = read('src/components/form-designer/RelationContentDesignPreview.vue')
  assert.ok(designPreview.includes('height="auto"'))
})
