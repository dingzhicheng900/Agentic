import { describe, expect, it } from 'vitest'
import { paginationItems } from './pagination-model'

describe('paginationItems', () => {
  it('总页数为 0 或非法值时不产出页码', () => {
    expect(paginationItems(1, 0)).toEqual([])
    expect(paginationItems(1, -3)).toEqual([])
    expect(paginationItems(1, 2.5)).toEqual([])
  })

  it('只有一页时只给首页', () => {
    expect(paginationItems(1, 1)).toEqual([1])
  })

  it('页数少时全部列出，不出现省略号', () => {
    expect(paginationItems(3, 5)).toEqual([1, 2, 3, 4, 5])
    expect(paginationItems(1, 3)).toEqual([1, 2, 3])
    expect(paginationItems(2, 4)).toEqual([1, 2, 3, 4])
  })

  it('首页常驻，当前页附近各留一页，其余折成省略号', () => {
    expect(paginationItems(5, 13)).toEqual([1, 'ellipsis', 4, 5, 6, 'ellipsis', 13])
    expect(paginationItems(8, 13)).toEqual([1, 'ellipsis', 7, 8, 9, 'ellipsis', 13])
  })

  it('靠近首页或末页时不再多余的省略号', () => {
    expect(paginationItems(1, 13)).toEqual([1, 2, 3, 'ellipsis', 13])
    expect(paginationItems(3, 13)).toEqual([1, 2, 3, 4, 'ellipsis', 13])
    expect(paginationItems(12, 13)).toEqual([1, 'ellipsis', 11, 12, 13])
    expect(paginationItems(13, 13)).toEqual([1, 'ellipsis', 11, 12, 13])
  })

  it('只缺一页的空档直接补上，不用省略号', () => {
    expect(paginationItems(3, 6)).toEqual([1, 2, 3, 4, 5, 6])
  })

  it('当前页越界时按边界页计算', () => {
    expect(paginationItems(99, 13)).toEqual([1, 'ellipsis', 11, 12, 13])
    expect(paginationItems(0, 13)).toEqual([1, 2, 3, 'ellipsis', 13])
  })
})
