import test from 'node:test'
import assert from 'node:assert/strict'
import {
  isSafeListHeaderColor,
  mergeListHeaderStyle,
  resolveListHeaderCellStyle,
  resolveListHeaderTooltip,
  sanitizeListHeaderStyle
} from '../list-header-style.js'

test('列头样式只保留允许属性和安全颜色', () => {
  assert.deepEqual(
    sanitizeListHeaderStyle({
      backgroundColor: ' #FFF ',
      textColor: 'rgba(0, 0, 0, 0.5)',
      bold: true,
      fontSize: 16,
      shadow: '0 1px 2px #000'
    }),
    { backgroundColor: '#FFF', textColor: 'rgba(0, 0, 0, 0.5)', bold: true, fontSize: 16 }
  )
  assert.deepEqual(sanitizeListHeaderStyle({
    backgroundColor: 'url(javascript:alert(1))',
    textColor: 'rgb(300, 0, 0)',
    bold: 'true',
    fontSize: 25
  }), {})
  assert.deepEqual(sanitizeListHeaderStyle({ fontSize: 14.5, bold: false }), { bold: false })
  assert.deepEqual(sanitizeListHeaderStyle(null), {})
  assert.deepEqual(sanitizeListHeaderStyle([]), {})
})

test('颜色白名单接受十六进制与合法 rgb/rgba，拒绝任意 CSS', () => {
  for (const color of ['#abc', '#A1B2C3', '#A1B2C366', 'rgb(0, 255, 128)', 'rgba(12, 34, 56, 0.25)', 'rgba(1,2,3,1)']) {
    assert.equal(isSafeListHeaderColor(color), true, color)
  }
  for (const color of ['', '#12', '#12345', 'rgb(256, 0, 0)', 'rgba(0, 0, 0, 1.5)', 'red', 'var(--x)', 'url(x)', null]) {
    assert.equal(isSafeListHeaderColor(color), false, String(color))
  }
})

test('列级样式按属性覆盖全局样式，未设置属性继续继承', () => {
  const globalStyle = { backgroundColor: '#F5F7FA', textColor: '#303133', bold: true, fontSize: 14 }
  assert.deepEqual(mergeListHeaderStyle(globalStyle, { backgroundColor: '#ECF5FF', bold: false }), {
    backgroundColor: '#ECF5FF',
    textColor: '#303133',
    bold: false,
    fontSize: 14
  })
  assert.deepEqual(resolveListHeaderCellStyle(globalStyle, { fontSize: 16 }), {
    backgroundColor: '#F5F7FA',
    color: '#303133',
    fontWeight: '700',
    fontSize: '16px'
  })
  assert.deepEqual(resolveListHeaderCellStyle(globalStyle, { bold: false }), {
    backgroundColor: '#F5F7FA',
    color: '#303133',
    fontWeight: '400',
    fontSize: '14px'
  })
  assert.deepEqual(resolveListHeaderCellStyle({}, {}), {})
})

test('列头说明只取列配置或运行时解析结果，未配置时不回退实体帮助说明', () => {
  assert.equal(resolveListHeaderTooltip(
    { columnConfig: { headerTooltip: '  列配置说明  ' }, resolvedHeaderTooltip: '运行时说明' }
  ), '列配置说明')
  assert.equal(resolveListHeaderTooltip(
    { columnConfig: '{"headerTooltip":"  JSON 列配置说明  "}', resolvedHeaderTooltip: '运行时说明' }
  ), 'JSON 列配置说明')
  assert.equal(resolveListHeaderTooltip(
    { columnConfig: '{"headerTooltip":"   "}', resolvedHeaderTooltip: '  运行时说明  ' }
  ), '运行时说明')
  assert.equal(resolveListHeaderTooltip(
    { columnConfig: '{"sortable":true}', resolvedHeaderTooltip: null, helpText: '  实体帮助  ' }
  ), '')
  assert.equal(resolveListHeaderTooltip({ columnConfig: '{}' }), '')
})
