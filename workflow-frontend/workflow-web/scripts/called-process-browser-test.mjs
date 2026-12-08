import assert from 'node:assert/strict'
import { createServer } from 'vite'
import { spawn } from 'node:child_process'
import { mkdtempSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import path from 'node:path'

// 使用真实 bpmn-js 命令栈验证转换及撤销，防止内部节点和外围连线丢失。
const harness = `
import Modeler from 'bpmn-js/lib/Modeler'
import { createApp, h, shallowRef } from 'vue'
import { createPinia } from 'pinia'
import { createRouter, createMemoryHistory } from 'vue-router'
import ElementPlus from 'element-plus'
import 'element-plus/dist/index.css'
import Panel from '/src/components/NodeConfigPanel.vue'
import request from '/src/utils/request.js'
request.get=async url=>{
  if(url==='/process/published') return [{id:'1',processKey:'parent',processName:'当前流程'},{id:'2',processKey:'other_process',processName:'其他实体流程'}]
  if(url==='/entity/process/1') return {id:'entity-a',entityCode:'parent_entity'}
  return []
}
import flowable from '/src/assets/flowable.json'
import { readCalledProcessConfig, validateCalledProcessConfig, replaceWithCalledProcess } from '/src/components/node-config/calledProcessConfig.js'
import { updateBpmnExtensionProperty } from '/src/components/node-config/bpmnExtensionProperties.js'
import 'bpmn-js/dist/assets/diagram-js.css'
const modeler=new Modeler({container:'#app',moddleExtensions:{flowable}})
const selected=shallowRef(null)
await modeler.createDiagram()
const modeling=modeler.get('modeling'), factory=modeler.get('elementFactory'), registry=modeler.get('elementRegistry')
const root=modeler.get('canvas').getRootElement(), start=registry.get('StartEvent_1')
const sub=modeling.createShape(factory.createShape({type:'bpmn:SubProcess',isExpanded:true}),{x:460,y:260},root)
modeling.updateProperties(sub,{id:'sub',name:'原内嵌子流程'})
const inside=modeling.createShape(factory.createShape({type:'bpmn:UserTask'}),{x:460,y:260},sub)
modeling.updateProperties(inside,{id:'inside'})
const after=modeling.createShape(factory.createShape({type:'bpmn:UserTask'}),{x:800,y:260},root)
modeling.updateProperties(after,{id:'after'})
modeling.connect(start,sub,{type:'bpmn:SequenceFlow'})
modeling.connect(sub,after,{type:'bpmn:SequenceFlow'})
const config={...readCalledProcessConfig(),calledElement:'other_process',entityBinding:'existing',entityRecordId:'\${related.id}'}
const legacy=modeling.createShape(factory.createShape({type:'bpmn:CallActivity'}),{x:460,y:550},root)
modeling.updateProperties(legacy,{id:'legacy',calledElement:config.calledElement})
updateBpmnExtensionProperty(legacy,modeler.get('moddle'),modeling,'callConfig',JSON.stringify(config))
const legacyCase=modeling.createShape(factory.createShape({type:'bpmn:CallActivity'}),{x:680,y:550},root)
modeling.updateProperties(legacyCase,{id:'legacyCase',calledElement:'old_case'})
updateBpmnExtensionProperty(legacyCase,modeler.get('moddle'),modeling,'callConfig',JSON.stringify({calledElement:'old_case',callActivityType:'cmmn'}))
function select(element){element._modeler=modeler;selected.value=element}
modeler.on('element.click',event=>select(event.element))
function mountPanel(){
  select(registry.get('sub'))
  const router=createRouter({history:createMemoryHistory(),routes:[{path:'/',component:{render:()=>null}}]})
  createApp({setup:()=>()=>h(Panel,{element:selected.value,processId:'1'})}).use(createPinia()).use(router).use(ElementPlus).mount('#panel')
}
function persisted(id='sub'){return registry.get(id).businessObject.extensionElements.values.find(e=>e.$type==='flowable:Properties').values.find(e=>e.name==='callConfig').value}
function state(){const node=registry.get('sub');return {type:node.type,id:node.id,name:node.businessObject.name,inside:!!registry.get('inside'),incoming:node.incoming.map(f=>f.source.id),outgoing:node.outgoing.map(f=>f.target.id),calledElement:node.businessObject.calledElement}}
window.calledTest={state,mountPanel,persisted,select:id=>select(registry.get(id)),convert:()=>{replaceWithCalledProcess(modeler,registry.get('sub'),config);return state()},undo:()=>{modeler.get('commandStack').undo();return state()},redo:()=>{modeler.get('commandStack').redo();return state()},xml:async()=>(await modeler.saveXML({format:true})).xml,readCalledProcessConfig,validateCalledProcessConfig,settle:async()=>{}}
`
const fixture = mkdtempSync(path.resolve('.called-process-fixture-'))
writeFileSync(path.join(fixture, 'index.html'), '<html><body><div id="app" style="width:900px;height:800px"></div><div id="panel" style="position:absolute;right:0;top:0;width:480px;height:100vh;background:white"></div><script type="module" src="./main.js"></script></body></html>')
writeFileSync(path.join(fixture, 'main.js'), harness)
const profile = mkdtempSync(path.join(tmpdir(), 'flow-called-process-chrome-'))
let browser, ws, server, nextId = 0
const pending = new Map(), errors = []
const sleep = ms => new Promise(resolve => setTimeout(resolve, ms))
async function send(method, params = {}) {
  const id = ++nextId
  const promise = new Promise((resolve, reject) => {
    const timer = setTimeout(() => { pending.delete(id); reject(Error('CDP timeout: ' + method)) }, 15000)
    pending.set(id, { resolve: value => { clearTimeout(timer); resolve(value) }, reject })
  })
  ws.send(JSON.stringify({ id, method, params }))
  return promise
}
async function evaluate(expression) {
  const result = await send('Runtime.evaluate', { expression, awaitPromise: true, returnByValue: true })
  if (result.exceptionDetails) throw Error(result.exceptionDetails.exception?.description || JSON.stringify(result.exceptionDetails))
  return result.result.value
}
async function until(expression) {
  for (let i = 0; i < 100; i++) {
    try { if (await evaluate(expression)) return }
    catch (error) { if (!/navigated|context was destroyed|Cannot find context/.test(error.message)) throw error }
    await sleep(100)
  }
  throw Error('等待失败: ' + expression + '\n' + await evaluate('document.body.innerText'))
}
try {
  server = await createServer({ cacheDir: path.join(fixture, 'cache'), optimizeDeps: { include: ['axios'], entries: [path.join(fixture, 'index.html')] }, server: { host: '127.0.0.1', port: 3427, strictPort: true } })
  await server.listen()
  browser = spawn(process.env.CHROME_PATH || '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome', ['--headless=new', '--disable-gpu', '--no-first-run', '--no-default-browser-check', '--remote-debugging-port=9427', '--user-data-dir=' + profile, 'about:blank'], { stdio: 'ignore' })
  let targets
  for (let i = 0; i < 100; i++) { try { targets = await (await fetch('http://127.0.0.1:9427/json/list')).json(); break } catch { await sleep(100) } }
  assert.ok(targets?.length, 'Chrome 未启动')
  ws = new WebSocket(targets.find(target => target.type === 'page').webSocketDebuggerUrl)
  ws.addEventListener('message', event => {
    const data = JSON.parse(event.data)
    if (data.id && pending.has(data.id)) { const request = pending.get(data.id); pending.delete(data.id); data.error ? request.reject(Error(JSON.stringify(data.error))) : request.resolve(data.result) }
    if (data.method === 'Runtime.exceptionThrown') errors.push(data.params.exceptionDetails.exception?.description || data.params.exceptionDetails.text)
  })
  await new Promise((resolve, reject) => { ws.addEventListener('open', resolve, { once: true }); ws.addEventListener('error', reject, { once: true }) })
  await send('Runtime.enable'); await send('Page.enable')
  await send('Emulation.setDeviceMetricsOverride', { width: 1440, height: 1100, deviceScaleFactor: 1, mobile: false })
  await send('Page.navigate', { url: 'http://127.0.0.1:3427/' + path.basename(fixture) + '/index.html' })
  await until('Boolean(window.calledTest)')

  const before=await evaluate('calledTest.state()')
  assert.equal(before.type,'bpmn:SubProcess')
  assert.equal(before.inside,true)
  const converted=await evaluate('calledTest.convert()')
  assert.deepEqual(converted,{...before,type:'bpmn:CallActivity',inside:false,calledElement:'other_process'})
  assert.match(await evaluate('calledTest.xml()'),/entityRecordId/)
  assert.deepEqual(await evaluate('calledTest.undo()'),before)
  assert.deepEqual(await evaluate('calledTest.redo()'),converted)
  await evaluate('calledTest.undo()')
  assert.deepEqual(await evaluate('calledTest.convert()'),converted)
  assert.equal(await evaluate('Object.hasOwn(calledTest.readCalledProcessConfig({calledElement:"legacy"}), "entityBinding")'),false)
  assert.equal(await evaluate('Object.hasOwn(calledTest.readCalledProcessConfig(), "entityRecordId")'),false)
  assert.equal(await evaluate('calledTest.validateCalledProcessConfig({calledElement:"child",entityBinding:"existing",callActivityType:"bpmn",entityRecordId:"${related.id}"})'),'')
  assert.notEqual(await evaluate('calledTest.validateCalledProcessConfig({calledElement:"child",entityBinding:"existing",callActivityType:"bpmn",entityRecordId:"${bean.run()}"})'),'')
  // 实际点击面板，验证新调用可直接应用，以及弹窗单选、取消和应用后的回显。
  await evaluate('calledTest.undo();calledTest.mountPanel()')
  await until("document.body.innerText.includes('子流程来源')")
  await evaluate("[...document.querySelectorAll('.el-radio')].find(e=>e.textContent.includes('调用已有流程')).click()")
  const callSection = "[...document.querySelectorAll('#panel .settings-section__header')].find(button => button.querySelector('strong')?.textContent === '调用流程')"
  await until(`Boolean(${callSection})`)
  assert.deepEqual(
    await evaluate("[...document.querySelectorAll('#panel .config-section > .settings-section > .settings-section__header strong')].map(heading => heading.textContent)"),
    ['子流程来源', '调用流程', '基本配置']
  )
  await evaluate(`if (${callSection}.getAttribute('aria-expanded') === 'false') ${callSection}.click()`)
  const trigger = "document.querySelector('#panel .called-process-picker button')"
  const dialog = "document.querySelector('[role=dialog]')"
  const pickButton = label => `[...${dialog}.querySelectorAll('button')].find(button => button.textContent.trim() === '${label}')`
  const bindingFieldVisible = "/关联实体记录|记录 ID 来源/.test(document.querySelector('#panel').innerText)"
  assert.equal(await evaluate(bindingFieldVisible), false)
  assert.equal(await evaluate("/调用方式|CMMN案例/.test(document.querySelector('#panel').innerText)"), false)
  await evaluate(`${trigger}.click()`)
  await until(`${dialog}?.innerText.includes('其他实体流程')`)
  assert.equal(await evaluate(`${dialog}.innerText.includes('当前流程')`), false)
  assert.equal(await evaluate(`${pickButton('确认选择')}.disabled`), true)
  await evaluate(`${dialog}.querySelector('.picker-radio').click(); ${pickButton('取消')}.click()`)
  await until(`!${dialog} || ${dialog}.getClientRects().length === 0`)
  assert.equal(await evaluate(`${trigger}.textContent.trim()`), '选择要调用的子流程')
  await evaluate(`${trigger}.click()`)
  await until(`Boolean(${dialog}?.querySelector('input[aria-label="搜索子流程"]'))`)
  const search = `${dialog}.querySelector('input[aria-label="搜索子流程"]')`
  const searchFor = keyword => evaluate(`{
    const input = ${search}; input.value = ${JSON.stringify(keyword)};
    input.dispatchEvent(new Event('input', { bubbles: true }))
  }`)
  await searchFor('no_matching_process')
  await until(`${dialog}?.innerText.includes('未找到匹配的流程')`)
  await searchFor('OTHER_PROCESS')
  await until(`${dialog}?.innerText.includes('其他实体流程')`)
  await evaluate(`${dialog}.querySelector('.picker-radio').click()`)
  await until(`!${pickButton('确认选择')}.disabled`)
  await evaluate(`${pickButton('确认选择')}.click()`)
  await until(`${trigger}.textContent.includes('其他实体流程')`)
  const applyConfiguration = "[...document.querySelectorAll('button')].find(e=>e.textContent.includes('应用到画布')).click()"
  await evaluate(applyConfiguration)
  await until("calledTest.state().type==='bpmn:CallActivity'")
  const newConfig = JSON.parse(await evaluate('calledTest.persisted()'))
  assert.equal(newConfig.calledElement, 'other_process')
  assert.equal(newConfig.callActivityType, 'bpmn')
  assert.equal(Object.hasOwn(newConfig, 'entityRecordId'), false)
  assert.equal(Object.hasOwn(newConfig, 'entityBinding'), false)
  await evaluate("calledTest.select('after')")
  await sleep(100)
  await evaluate("calledTest.select('sub')")
  await until(`${trigger}?.textContent.includes('其他实体流程 (other_process)')`)
  const shot=await send('Page.captureScreenshot',{format:'png',captureBeyondViewport:true})
  writeFileSync('/tmp/flow-called-process-panel.png',Buffer.from(shot.data,'base64'))

  // 新调用活动仍可保存目录之外的 Key，并在再次打开弹窗时回显。
  await evaluate(`${trigger}.click()`)
  await until(`${dialog}?.innerText.includes('手动填写调用标识')`)
  await evaluate(`[...${dialog}.querySelectorAll('.el-radio')].find(radio => radio.textContent.includes('手动填写调用标识')).click()`)
  const manualInput = `${dialog}.querySelector('input[aria-label="调用标识"]')`
  await until(`Boolean(${manualInput})`)
  await evaluate(`{
    const input = ${manualInput}; input.value = ' legacy_process ';
    input.dispatchEvent(new Event('input', { bubbles: true }))
  }`)
  await until(`!${pickButton('确认选择')}.disabled`)
  await evaluate(`${pickButton('确认选择')}.click()`)
  await until(`${trigger}.textContent.trim() === 'legacy_process'`)
  await evaluate(applyConfiguration)
  assert.equal(JSON.parse(await evaluate('calledTest.persisted()')).calledElement, 'legacy_process')
  await until(`!${dialog} || ${dialog}.getClientRects().length === 0`)
  await evaluate(`${trigger}.click()`)
  await until(`${manualInput}?.value === 'legacy_process'`)

  // 已保存的实体绑定继续生效，修改其他调用参数时保留记录来源。
  await evaluate("calledTest.select('legacy')")
  await until(`${trigger}?.textContent.includes('其他实体流程 (other_process)')`)
  assert.equal(await evaluate(bindingFieldVisible), false)
  await evaluate("[...document.querySelectorAll('#panel .settings-section__header')].find(button => button.querySelector('strong')?.textContent === '参数传递').click()")
  await evaluate(`{
    const input = document.querySelector('#panel input[placeholder="子流程的业务Key"]')
    input.value = 'legacy-business-key'
    input.dispatchEvent(new Event('input', { bubbles: true }))
  }`)
  await evaluate(applyConfiguration)
  const legacyConfig = JSON.parse(await evaluate('calledTest.persisted("legacy")'))
  assert.equal(legacyConfig.businessKey, 'legacy-business-key')
  assert.equal(legacyConfig.entityBinding, 'existing')
  assert.equal(legacyConfig.entityRecordId, '${related.id}')

  // 旧案例调用须显式改选已发布的流程，避免直接用原案例编码发起 BPMN。
  await evaluate("calledTest.select('legacyCase')")
  await until("document.querySelector('#panel').innerText.includes('此节点保存了旧案例调用')")
  await evaluate(applyConfiguration)
  await until("[...document.querySelectorAll('.el-message')].some(e => e.textContent.includes('请重新选择已发布的 BPMN 流程'))")
  assert.equal(JSON.parse(await evaluate('calledTest.persisted("legacyCase")')).callActivityType, 'cmmn')
  await evaluate(`${trigger}.click()`)
  await until(`${dialog}?.innerText.includes('其他实体流程')`)
  assert.equal(await evaluate(`${dialog}.innerText.includes('手动填写调用标识')`), false)
  await evaluate(`${dialog}.querySelector('.picker-radio').click()`)
  await until(`!${pickButton('确认选择')}.disabled`)
  await evaluate(`${pickButton('确认选择')}.click()`)
  await until(`${trigger}.textContent.includes('其他实体流程')`)
  await evaluate(applyConfiguration)
  const replacedCase = JSON.parse(await evaluate('calledTest.persisted("legacyCase")'))
  assert.equal(replacedCase.calledElement, 'other_process')
  assert.equal(replacedCase.callActivityType, 'bpmn')
  assert.deepEqual(errors,[])
  console.log('PASS: 子流程弹窗、手动 Key、转换与撤销、保留历史绑定、旧案例调用重新选择 BPMN')
} finally {
  ws?.close()
  if (browser && browser.exitCode === null) {
    const exited = new Promise(resolve => browser.once('exit', resolve))
    browser.kill()
    await Promise.race([exited, sleep(3000)])
  }
  await server?.close()
  rmSync(fixture,{recursive:true,force:true}); rmSync(profile,{recursive:true,force:true,maxRetries:5,retryDelay:100})
}
