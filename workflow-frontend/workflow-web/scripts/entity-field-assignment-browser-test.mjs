import assert from 'node:assert/strict'
import { createServer } from 'vite'
import { chromium } from '@playwright/test'
import { mkdtempSync, writeFileSync, rmSync, existsSync } from 'node:fs'
import path from 'node:path'

// 真实动作面板、字段编辑器与请求适配器完成创建、保存和重开；HTTP 响应在浏览器拦截，不连接业务库。
const fixture = mkdtempSync(path.resolve('.field-assignment-fixture-'))
writeFileSync(path.join(fixture, 'index.html'), '<html><head><meta charset="utf-8"></head><body><div id="app"></div><script type="module" src="./main.js"></script></body></html>')
writeFileSync(path.join(fixture, 'main.js'), `
import { createApp, ref, h } from 'vue'
import { createPinia } from 'pinia'
import { createRouter, createMemoryHistory } from 'vue-router'
import ElementPlus from 'element-plus'
import 'element-plus/dist/index.css'
import Panel from '/src/components/FlowActionConfigPanel.vue'
import { processActionApi } from '/src/api/processAction.js'
const fields = [
 {fieldCode:'note',fieldName:'说明',fieldType:'STRING'},
 {fieldCode:'flag',fieldName:'生效标志',fieldType:'BOOLEAN'},
 {fieldCode:'serial',fieldName:'业务长整数',fieldType:'LONG'},
 {fieldCode:'quantity',fieldName:'数量',fieldType:'INTEGER'},
 {fieldCode:'amount',fieldName:'金额',fieldType:'DECIMAL'},
 {fieldCode:'result',fieldName:'评审结果',fieldType:'SELECT',options:[{value:'YES',label:'通过'},{value:'NO',label:'停用',disabled:true}]}]
const state = { actions:[], saved:[], fail:false, fieldMode:'normal' }
const processId=ref('process'), elementId=ref('flow')
processActionApi.findDraftActionsByBinding = async () => state.actions
processActionApi.timingOptions = async () => [{value:'TRANSITION_TAKEN',label:'经过连线时',defaultExecutionMode:'IN_TRANSACTION',defaultFailurePolicy:'ROLLBACK'}]
processActionApi.failureStrategies = async () => []
processActionApi.saveAction = async action => { state.saved.push(structuredClone(action)); state.actions=[{...action,id:'saved'}] }
const router=createRouter({history:createMemoryHistory(),routes:[{path:'/',component:{render:()=>null}}]})
createApp({setup:()=>()=>h(Panel,{key:elementId.value,processId:processId.value,scopeType:'SEQUENCE_FLOW',
  elementId:elementId.value,elementName:'审批通过',bpmnType:'bpmn:SequenceFlow',
  upstreamVariables:[{name:'reviewCount',label:'接口查询'}]})})
 .use(createPinia()).use(router).use(ElementPlus).mount('#app')
window.assignmentTest={state,processId,elementId,fields}
`)
const handler = {
  id: 'assignment-definition', key: 'entityFieldAssignmentFlowActionHandler',
  sourceName: 'entityFieldAssignmentFlowActionHandler', displayName: '实体字段赋值',
  capabilityType: 'FLOW_ACTION', status: 'ACTIVE', description: '为当前实体字段写入固定值',
  implementationClass: 'com.workflow.process.action.EntityFieldAssignmentFlowActionHandler',
  supportedTriggerTimings: ['TRANSITION_TAKEN'], supportedExecutionModes: ['IN_TRANSACTION'],
  recommendedExecutionMode: 'IN_TRANSACTION'
}
const handlers = [handler, ...Array.from({ length: 104 }, (_, index) => {
  const number = String(index + 1).padStart(3, '0')
  return { ...handler, id: `action-${number}`, key: `action-${number}`, displayName: `其他动作 ${number}` }
})]
let server, browser
try {
  server = await createServer({ cacheDir:path.join(fixture, 'cache'), optimizeDeps:{entries:[path.join(fixture, 'index.html')],include:['axios']},
    server:{host:'127.0.0.1',port:3432,strictPort:true} })
  await server.listen()
  const chrome = process.env.PLAYWRIGHT_EXECUTABLE_PATH || '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome'
  browser = await chromium.launch({headless:true,...(existsSync(chrome) ? {executablePath:chrome} : {})})
  const page = await browser.newPage({viewport:{width:1200,height:1100}})
  page.setDefaultTimeout(10000)
  const errors=[]; page.on('pageerror',error=>errors.push(error.message))
  page.on('console',message=>{ if(message.type()==='warning' && message.text().includes('Invalid prop')) errors.push(message.text()) })
  await page.route('**/api/extension-catalog/options?*', async route => {
    const query = new URL(route.request().url()).searchParams
    assert.equal(query.get('processConfigId'), 'process')
    assert.equal(query.get('capabilityType'), 'FLOW_ACTION')
    const keyword = query.get('keyword') || ''
    const data = [handler].filter(item => [item.displayName, item.key].some(value => value.includes(keyword)))
    await route.fulfill({ json: { code: 200, message: 'success', data } })
  })
  const pageRequests = []
  await page.route('**/api/extension-catalog/flow-action-options?*', async route => {
    const query = new URL(route.request().url()).searchParams
    assert.equal(query.get('processConfigId'), 'process')
    const keyword = query.get('keyword') || ''
    const pageNum = Number(query.get('pageNum'))
    const pageSize = Number(query.get('pageSize'))
    pageRequests.push({ keyword, pageNum, pageSize })
    const matched = handlers.filter(item => [item.displayName, item.key].some(value => value.includes(keyword)))
    const start = (pageNum - 1) * pageSize
    const data = { records: matched.slice(start, start + pageSize), total: matched.length, pageNum, pageSize }
    await route.fulfill({ json: { code: 200, message: 'success', data } })
  })
  // 保留真实 assignableFields 和响应解包，避免直接替换 API 方法掩盖候选加载的契约问题。
  await page.route('**/api/process-actions/process/*/assignable-fields', async route => {
    const { state, fields } = await page.evaluate(() => ({ state:assignmentTest.state, fields:assignmentTest.fields }))
    if (state.fail) return route.fulfill({status:500,json:{code:500,message:'加载字段失败'}})
    const data = state.fieldMode === 'empty' ? [] : state.fieldMode === 'invalid' ? {fields} : fields
    await route.fulfill({status:200,json:{code:200,message:'success',data}})
  })
  await page.goto('http://127.0.0.1:3432/' + path.basename(fixture) + '/index.html')
  await page.getByRole('button', { name: '添加动作', exact: true }).click()
  const dialog=page.getByRole('dialog', { name: /添加流程动作|编辑流程动作/ })
  const trigger = dialog.getByRole('button', { name: '请选择处理器', exact: true })
  await trigger.click()
  const picker = page.getByRole('dialog', { name: '选择流程动作处理器' })
  const row = picker.getByRole('row').filter({ hasText: handler.displayName })
  await row.waitFor()
  for (const label of [handler.displayName, handler.key, '已启用', handler.description]) {
    await row.getByText(label, { exact: true }).waitFor()
  }
  await row.getByRole('button', { name: '详情', exact: true }).click()
  const detail = page.getByRole('dialog', { name: '扩展详情' })
  await detail.getByText(handler.implementationClass, { exact: true }).waitFor()
  await detail.getByText('固定契约', { exact: true }).waitFor()
  await page.keyboard.press('Escape')
  await detail.waitFor({ state: 'hidden' })
  assert.equal(await picker.getByRole('button', { name: '确认选择', exact: true }).isDisabled(), true)
  await row.getByRole('radio').check()
  const pagination = picker.locator('.picker-pagination')
  assert.match(await pagination.locator('.el-pagination__total').innerText(), /105/)
  await pagination.locator('.el-pager li').filter({ hasText: /^11$/ }).click()
  await picker.getByText('其他动作 104', { exact: true }).waitFor()
  assert.deepEqual(pageRequests.at(-1), { keyword: '', pageNum: 11, pageSize: 10 })
  await picker.getByText(`已选 ${handler.displayName}`, { exact: true }).waitFor()
  assert.equal(await picker.getByRole('button', { name: '确认选择', exact: true }).isEnabled(), true)
  await pagination.locator('.el-select__wrapper').click()
  await page.getByRole('option', { name: '20/page', exact: true }).click()
  await picker.getByText('其他动作 019', { exact: true }).waitFor()
  assert.deepEqual(pageRequests.at(-1), { keyword: '', pageNum: 1, pageSize: 20 })
  await picker.getByRole('button', { name: '取消', exact: true }).click()
  await trigger.click()
  const search = picker.getByRole('textbox', { name: '搜索处理器' })
  await pagination.locator('.btn-next').click()
  await picker.getByText('其他动作 020', { exact: true }).waitFor()
  await search.fill('不存在的处理器')
  await search.press('Enter')
  await picker.getByText('未找到匹配的处理器', { exact: true }).waitFor()
  assert.deepEqual(pageRequests.at(-1), { keyword: '不存在的处理器', pageNum: 1, pageSize: 20 })
  await search.fill('其他动作')
  await search.press('Enter')
  await picker.getByText('其他动作 001', { exact: true }).waitFor()
  await pagination.locator('.btn-next').click()
  await picker.getByText('其他动作 021', { exact: true }).waitFor()
  assert.deepEqual(pageRequests.at(-1), { keyword: '其他动作', pageNum: 2, pageSize: 20 })
  await search.fill(handler.key)
  await picker.getByRole('button', { name: '查询', exact: true }).click()
  await row.getByRole('radio').check()
  await picker.getByRole('button', { name: '确认选择', exact: true }).click()
  await dialog.getByRole('button', { name: new RegExp(handler.displayName) }).waitFor()
  await dialog.getByRole('textbox').first().fill('写入实体字段')
  await dialog.getByRole('button',{name:'添加字段',exact:true}).waitFor()
  const addField=async (name) => {
    await dialog.getByRole('button',{name:'添加字段',exact:true}).click()
    const row=dialog.locator('.assignment-row').last()
    await row.locator('.el-select__wrapper').first().click()
    const options=await row.getByRole('combobox').first().getAttribute('aria-controls')
    await page.locator('#'+options).getByRole('option',{name,exact:true}).click()
    return row
  }
  const note=await addField('说明')
  await note.getByRole('textbox').last().fill('<img src=x onerror=window.injected=1>')
  await addField('生效标志') // 默认 false 必须作为布尔值保存。
  const serial=await addField('业务长整数')
  await serial.getByRole('textbox').last().fill('9223372036854775807')
  const result=await addField('评审结果')
  await result.locator('.el-select__wrapper').nth(1).click()
  const operations=await result.getByRole('combobox').nth(1).getAttribute('aria-controls')
  await page.locator('#'+operations).getByRole('option',{name:'清空',exact:true}).click()
  const selectVariable = async row => {
    const operation = row.getByRole('combobox', { name: '赋值方式' })
    await row.locator('.el-select__wrapper').nth(1).click()
    const options = page.locator('#' + await operation.getAttribute('aria-controls'))
    await options.getByRole('option', { name: '流程变量', exact: true }).click()
    return row.getByRole('combobox', { name: '流程变量名' })
  }
  const quantity = await addField('数量')
  const quantitySource = await selectVariable(quantity)
  await quantity.locator('.el-select__wrapper').nth(2).click()
  await quantitySource.fill('reviewCount')
  await page.getByRole('option', { name: '接口查询（reviewCount）', exact: true }).click()
  const amount = await addField('金额')
  const amountSource = await selectVariable(amount)
  await amountSource.fill('reviewAmount')
  await page.getByRole('option', { name: 'reviewAmount', exact: true }).click()
  await page.screenshot({path:'/private/tmp/flow-field-assignment-panel.png',fullPage:true})
  await dialog.getByRole('button',{name:'创建流程动作',exact:true}).click()
  await page.waitForFunction(()=>assignmentTest.state.saved.length===1)
  const saved=await page.evaluate(()=>assignmentTest.state.saved[0])
  assert.equal(saved.executionMode,'IN_TRANSACTION'); assert.equal(saved.failurePolicy,'ROLLBACK')
  assert.equal(saved.actionDefinitionId,'assignment-definition'); assert.equal(saved.elementId,'flow')
  const expected=[
    {fieldCode:'note',operation:'SET',value:'<img src=x onerror=window.injected=1>'},
    {fieldCode:'flag',operation:'SET',value:false},
    {fieldCode:'serial',operation:'SET',value:'9223372036854775807'},
    {fieldCode:'result',operation:'CLEAR'},
    {fieldCode:'quantity',operation:'VARIABLE',variableName:'reviewCount'},
    {fieldCode:'amount',operation:'VARIABLE',variableName:'reviewAmount'}]
  assert.deepEqual(JSON.parse(saved.paramsJson).assignments,expected)
  assert.equal(await page.evaluate(()=>window.injected),undefined)
  await page.locator('.action-ops').getByRole('button',{name:'编辑',exact:true}).click()
  await dialog.locator('.assignment-row').nth(3).waitFor()
  assert.equal(await dialog.locator('.assignment-row').nth(2).getByRole('textbox').last().inputValue(),'9223372036854775807')
  await dialog.locator('.assignment-row').nth(4).getByText('接口查询（reviewCount）', { exact: true }).waitFor()
  await dialog.locator('.assignment-row').nth(5).getByText('reviewAmount', { exact: true }).waitFor()
  await dialog.getByRole('button', { name: new RegExp(handler.displayName) }).click()
  await row.getByRole('radio', { checked: true }).waitFor()
  await picker.getByRole('button', { name: '确认选择', exact: true }).click()
  await dialog.getByRole('button',{name:'保存流程动作',exact:true}).click()
  await page.waitForFunction(()=>assignmentTest.state.saved.length===2)
  assert.deepEqual(JSON.parse(await page.evaluate(()=>assignmentTest.state.saved[1].paramsJson)).assignments,expected)
  // 非法旧配置和加载失败都不能被静默覆盖，必须明确修复或重试。
  await page.evaluate(()=>{ assignmentTest.state.actions[0].paramsJson='{'; assignmentTest.elementId.value='invalid' })
  await page.locator('.action-ops').getByRole('button',{name:'编辑',exact:true}).click()
  await dialog.getByRole('button',{name:'重新配置字段赋值',exact:true}).waitFor()
  await dialog.getByRole('button',{name:'保存流程动作',exact:true}).click()
  assert.equal(await page.evaluate(()=>assignmentTest.state.saved.length),2)
  await dialog.getByRole('button',{name:'取消',exact:true}).click()
  await page.evaluate(()=>assignmentTest.state.fail=true)
  await page.getByRole('button',{name:'字段赋值',exact:true}).click()
  await dialog.getByRole('button',{name:'重新加载字段',exact:true}).waitFor()
  await page.evaluate(()=>assignmentTest.state.fail=false)
  await dialog.getByRole('button',{name:'重新加载字段',exact:true}).click()
  await addField('说明')
  await dialog.getByRole('button',{name:'取消',exact:true}).click()
  // 历史流程没有合规发布字段时，显示原因且不允许继续添加一个必然为空的下拉框。
  await page.evaluate(()=>assignmentTest.state.fieldMode='empty')
  await page.getByRole('button',{name:'字段赋值',exact:true}).click()
  await dialog.getByText('当前实体没有可赋值的已发布普通字段，请检查实体发布版本及字段类型',{exact:true}).waitFor()
  assert.equal(await dialog.getByRole('button',{name:'添加字段',exact:true}).isDisabled(),true)
  assert.equal(await dialog.locator('.assignment-row').count(),0)
  await dialog.getByRole('button',{name:'取消',exact:true}).click()
  // 异常响应必须提示加载失败，不能按对象迭代出无名称的候选项；恢复响应后允许重试。
  await page.evaluate(()=>assignmentTest.state.fieldMode='invalid')
  await page.getByRole('button',{name:'字段赋值',exact:true}).click()
  await dialog.getByRole('button',{name:'重新加载字段',exact:true}).waitFor()
  assert.equal(await dialog.getByRole('button',{name:'添加字段',exact:true}).isDisabled(),true)
  await page.evaluate(()=>assignmentTest.state.fieldMode='normal')
  await dialog.getByRole('button',{name:'重新加载字段',exact:true}).click()
  await addField('说明')
  await dialog.getByRole('button',{name:'取消',exact:true}).click()
  assert.deepEqual(errors,[])
  console.log('字段赋值浏览器测试通过：处理器选择、上游和自定义变量、固定值与清空、保存回显及候选加载异常重试。')
} finally {
  await browser?.close(); await server?.close(); rmSync(fixture,{recursive:true,force:true})
}
