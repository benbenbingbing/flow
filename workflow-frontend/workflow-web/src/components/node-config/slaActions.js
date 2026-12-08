/** 回显历史规则时移除上级来源。混合规则保留其他人员，只有上级目标的规则直接移除。 */
export function withoutSlaManager(actions) {
  return actions.flatMap(rule => {
    const action = rule.actionType
    if (action === 'NOTIFY_MANAGER') return []

    const recipient = JSON.parse(rule.recipientConfigJson?.trim() || '{}')
    const target = JSON.parse(rule.targetConfigJson?.trim() || '{}')
    const hasManager = Object.hasOwn(recipient, 'includeManager')
    const managerTarget = String(target.targetType).toUpperCase() === 'MANAGER'
    if (!hasManager && !managerTarget) return [rule]

    const hasTargetUsers = Array.isArray(target.userIds)
      && target.userIds.some(value => String(value ?? '').trim())
    if (managerTarget && (action === 'TRANSFER' || action === 'ADD_SIGN')
        && !hasTargetUsers && !(action === 'TRANSFER' && String(target.userId ?? '').trim())) return []

    const hasRecipientUsers = Array.isArray(recipient.userIds)
      && recipient.userIds.some(value => String(value ?? '').trim())
    if (String(recipient.includeManager).toLowerCase() === 'true' && ['NOTIFY', 'ADD_CC'].includes(action)
        && String(recipient.includeAssignee ?? (action === 'NOTIFY')).toLowerCase() !== 'true'
        && String(recipient.includeFollowers).toLowerCase() !== 'true'
        && !hasRecipientUsers && !hasTargetUsers
        && !String(recipient.personResolver?.resolverCode ?? '').trim()) return []

    delete recipient.includeManager
    if (managerTarget) delete target.targetType
    return [{
      ...rule,
      recipientConfigJson: hasManager ? JSON.stringify(recipient) : rule.recipientConfigJson,
      targetConfigJson: managerTarget ? JSON.stringify(target) : rule.targetConfigJson
    }]
  })
}
