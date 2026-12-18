import test from 'node:test'
import assert from 'node:assert/strict'
import {
  LIST_DEFAULT_SORT_LIMIT,
  moveListDefaultSort,
  normalizeListDefaultSorts
} from '../list-default-sort.js'

test('默认排序规范化过滤空字段、去重、规范方向并限制最多 3 项', () => {
  assert.equal(LIST_DEFAULT_SORT_LIMIT, 3)
  assert.deepEqual(normalizeListDefaultSorts([
    { field: ' priority ', direction: 'desc' },
    { field: '', direction: 'ASC' },
    { field: 'Priority', direction: 'ASC' },
    { field: 'createdAt', direction: 'unknown' },
    { field: 'amount', direction: 'DESC' },
    { field: 'ignored', direction: 'ASC' }
  ]), [
    { field: 'priority', direction: 'DESC' },
    { field: 'createdAt', direction: 'ASC' },
    { field: 'amount', direction: 'DESC' }
  ])
  assert.deepEqual(normalizeListDefaultSorts(null), [])
  assert.deepEqual(normalizeListDefaultSorts('priority DESC'), [])
})

test('调整默认排序优先级保持数组顺序，越界时不变', () => {
  const sorts = [
    { field: 'priority', direction: 'DESC' },
    { field: 'createdAt', direction: 'ASC' },
    { field: 'amount', direction: 'DESC' }
  ]
  const original = structuredClone(sorts)
  assert.deepEqual(moveListDefaultSort(sorts, 2, -1).map(item => item.field), ['priority', 'amount', 'createdAt'])
  assert.deepEqual(sorts, original, '调整优先级不能修改传入数组')
  assert.deepEqual(moveListDefaultSort(sorts, 0, -1), sorts)
  assert.deepEqual(moveListDefaultSort(sorts, 2, 1), sorts)
  assert.deepEqual(moveListDefaultSort(sorts, 9, 1), sorts)
})
