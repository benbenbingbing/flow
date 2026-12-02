import { nextTick } from 'vue'

const errorSelector = '.el-form-item.is-error, .custom-validation-error, .field-error, .el-alert--error'
const formItemSelector = '.el-form-item'
const formItemErrorSelector = '.el-form-item__error'

function isVisible(element) {
  return element?.isConnected && !element.closest('[aria-hidden="true"]') && element.getClientRects().length > 0
}

function findFieldMessage(field) {
  return [...field.querySelectorAll(formItemErrorSelector)].find(element =>
    element.closest(formItemSelector) === field && isVisible(element)
  )
}

/** Element Plus 先标记字段错误，再延迟渲染提示。隐藏提示的字段仍可正常定位。 */
function waitForFieldMessage(field) {
  const message = findFieldMessage(field)
  if (message || !field.matches('.is-error')) return message

  return new Promise(resolve => {
    const finish = message => {
      observer.disconnect()
      clearTimeout(timeout)
      resolve(message)
    }
    const observer = new MutationObserver(() => {
      const message = findFieldMessage(field)
      if (message) finish(message)
    })
    // 当前 FormItem 将提示防抖 100ms。只等待目标字段，避免未展示文案时卡住提交。
    const timeout = setTimeout(() => finish(findFieldMessage(field)), 200)
    observer.observe(field, { childList: true, subtree: true })
  })
}

/**
 * 在宿主激活错误页签后，把字段和对应的错误提示一起滚入可视区。
 * 子表校验可能只向父级返回通用错误，优先定位真正报错的子行。
 */
export async function scrollToFormValidationError(root, field) {
  await nextTick()
  const visibleField = isVisible(field) ? field : null
  const scope = visibleField || root
  const target = [...(scope?.querySelectorAll(errorSelector) || [])].find(isVisible)
    || visibleField
  if (!target) return

  const fieldTarget = target.matches(formItemErrorSelector)
    ? target.closest(formItemSelector) || target
    : target
  const message = target.matches(formItemSelector)
    ? await waitForFieldMessage(target)
    : target

  // 折叠展开会裁剪内容，错误提示入场时也会从零高度放大，需等实际边界稳定。
  const expanding = []
  for (let parent = target.parentElement; parent; parent = parent.parentElement) {
    if (parent.classList.contains('el-collapse-transition-enter-active')) expanding.push(parent)
  }
  const messageEntering = message?.classList.contains('el-zoom-in-top-enter-active')
  if (expanding.length || messageEntering) {
    await new Promise(resolve => requestAnimationFrame(() => requestAnimationFrame(resolve)))
    const transitions = expanding.flatMap(element => element.getAnimations())
      .filter(animation => animation.transitionProperty === 'max-height')
    if (messageEntering) {
      transitions.push(...message.getAnimations().filter(animation => animation.transitionProperty === 'transform'))
    }
    await Promise.allSettled(transitions.map(animation => animation.finished))
  }
  // Element Plus 将提示绝对定位在字段框下方，字段可见后仍要检查提示是否需要补滚。
  const options = { block: 'nearest', inline: 'nearest', behavior: 'instant' }
  if (isVisible(fieldTarget)) fieldTarget.scrollIntoView(options)
  if (message !== fieldTarget && isVisible(message)) {
    // 留出底部间距，避免滚动坐标取整后最后一行仍紧贴裁切边界。
    const previousMargin = message.style.scrollMarginBlockEnd
    try {
      message.style.scrollMarginBlockEnd = '8px'
      message.scrollIntoView(options)
    } finally {
      message.style.scrollMarginBlockEnd = previousMargin
    }
  }
}
