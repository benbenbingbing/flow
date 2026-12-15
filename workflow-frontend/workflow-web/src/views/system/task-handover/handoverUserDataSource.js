/**
 * 将交接专用人员范围接入统一选择弹窗，避免普通用户接口漏掉禁用、已删除的来源人员。
 * 人员查询、总数与分页由服务端完成，弹窗只消费当前页；来源人由服务端在查询内排除，
 * total 与实际条数一致，前端不再二次过滤。姓名回显沿用已加载记录，不再请求普通人员接口。
 */
export function createHandoverUserDataSource(api, { targetOnly = false, getSourceUserId = () => '' } = {}) {
  const knownUsers = new Map()
  let searchVersion = 0
  return {
    async list({ keyword = '', pageNum = 1, pageSize = 10 }) {
      const version = ++searchVersion
      const normalizedKeyword = String(keyword).trim()
      const result = await api.users({
        keyword: normalizedKeyword,
        targetOnly,
        // 来源人随查询传给后端排除，避免其占用接收人分页名额导致 total 偏大。
        excludeUserId: String(getSourceUserId() || '') || undefined,
        pageNum,
        pageSize
      })
      const records = Array.isArray(result) ? result : (result?.records || [])
      const total = Array.isArray(result) ? records.length : Number(result?.total || 0)
      const rows = records.map(user => ({
        ...user,
        id: String(user.id),
        name: user.nickname || user.username || String(user.id),
        code: user.username || String(user.id),
        entityType: 'USER'
      }))
      // 旧搜索可以结束，但不能覆盖最新人员快照；已选择的人在后续搜索后仍能显示姓名。
      if (version === searchVersion) {
        for (const user of rows) knownUsers.set(user.id, user)
      }
      return { records: rows, total }
    },
    async batch(values, valueKey = 'id') {
      return values.map(value => valueKey === 'id'
        ? knownUsers.get(String(value))
        : [...knownUsers.values()].find(user => user.code === String(value))).filter(Boolean)
    }
  }
}
