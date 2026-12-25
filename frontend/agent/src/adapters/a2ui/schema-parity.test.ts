import { describe, expect, it } from 'vitest'
// Vite 的 ?raw 原样给文件内容（vitest 可跑）：后端副本与包内文件都用相对路径读，
// 包内路径绕 exports 字段直接指 node_modules（该包没有导出 schemas 子路径）
import backendAgentToRenderer from '../../../../../backend/agent/webagent/src/main/resources/a2ui/agent_to_renderer.json?raw'
import backendCommonTypes from '../../../../../backend/agent/webagent/src/main/resources/a2ui/common_types.json?raw'
import backendCatalog from '../../../../../backend/agent/webagent/src/main/resources/a2ui/catalog.json?raw'
import packageAgentToRenderer from '../../../node_modules/@a2ui/web_core/src/v1_0/schemas/agent_to_renderer.json?raw'
import packageCommonTypes from '../../../node_modules/@a2ui/web_core/src/v1_0/schemas/common_types.json?raw'
import packageCatalog from '../../../node_modules/@a2ui/web_core/src/v1_0/schemas/catalogs/basic/catalog.json?raw'

/**
 * 后端 resources/a2ui/ 的三份官方文件与前端已安装的 @a2ui/web_core 包内文件逐字节一致（验收 7）：
 * 后端校验用的 schema 与前端渲染器用的必然是同一版本。
 * 升级 @a2ui/web_core 后这条测试会失败，提醒按包内文件重新复制到 backend/agent/webagent/src/main/resources/a2ui/。
 */
describe('后端官方 schema 与 @a2ui/web_core 逐字节一致', () => {
  it('agent_to_renderer.json', () => {
    expect(backendAgentToRenderer).toBe(packageAgentToRenderer)
  })

  it('common_types.json', () => {
    expect(backendCommonTypes).toBe(packageCommonTypes)
  })

  it('catalog.json', () => {
    expect(backendCatalog).toBe(packageCatalog)
  })
})
