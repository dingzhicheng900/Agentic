import { describe, expect, it } from 'vitest'
import { describeTool, toolCatalog } from './tool-catalog'

const hasChinese = (text: string) => /[\u4e00-\u9fa5]/.test(text)

describe('describeTool', () => {
  it('收录过的工具给中文名、说明与图标', () => {
    const tool = describeTool('execute_shell_command')

    expect(tool.registered).toBe(true)
    expect(tool.label).toBe('执行命令')
    expect(tool.description).toBeTruthy()
    expect(tool.toolName).toBe('execute_shell_command')
    expect(tool.icon).toBeDefined()
  })

  it('未收录的工具也有中文兜底，不把英文标识符当主标题', () => {
    const tool = describeTool('some_brand_new_tool')

    expect(tool.registered).toBe(false)
    expect(hasChinese(tool.label)).toBe(true)
    // 原始标识符仍然保留，界面上作为次要信息展示，不丢信息
    expect(tool.toolName).toBe('some_brand_new_tool')
  })

  it('会议室四个工具都有中文名与说明', () => {
    for (const name of [
      'query_meeting_rooms',
      'book_meeting_room',
      'cancel_meeting_booking',
      'reschedule_meeting_booking',
    ]) {
      const tool = describeTool(name)
      expect(tool.registered).toBe(true)
      expect(hasChinese(tool.label)).toBe(true)
      expect(hasChinese(tool.description)).toBe(true)
    }
  })

  it('空名字、null 与多余空白都不会炸', () => {
    expect(describeTool(undefined).registered).toBe(false)
    expect(describeTool(null).registered).toBe(false)
    expect(describeTool('  ').toolName).toBe('')
    expect(describeTool('  read_file  ').registered).toBe(true)
  })

  it('目录里每一条的标签与说明都是中文', () => {
    for (const [name, entry] of Object.entries(toolCatalog)) {
      expect(hasChinese(entry.label), `${name} 的 label`).toBe(true)
      expect(hasChinese(entry.description), `${name} 的 description`).toBe(true)
    }
  })
})
