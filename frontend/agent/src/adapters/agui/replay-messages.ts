import type { ThreadMessageLike } from '@assistant-ui/react'
import { fromAgUiMessages } from '@assistant-ui/react-ag-ui'
import { MESSAGE_KIND_USER_ACTION, type MessageView } from '@/entities/message'
import { blocksToMessages } from './blocks-to-messages'
import { toAgUiHistory } from './history-to-agui'
import { decorateReplay } from './replay-decoration'

/**
 * 历史消息 → assistant-ui 消息（给 ExportedMessageRepository.fromArray），逐行转换。
 * 一行 assistant 落库行对应一轮回复，两条路径：
 * - 有块序列（message_blocks 上线之后）：按与实时一致的拆分规则还原成「多条助手消息 × 有序部件」，
 *   状态与耗时在装配时就带上（见 blocks-to-messages）。
 * - 没有块序列（老数据）：AG-UI 消息 → fromAgUiMessages 的拍平形态（全部思考 + 全部正文 + 全部工具，
 *   一条消息），再由 decorateReplay 补状态与耗时。先后顺序还原不出来，保持这份数据落库时的回放样子。
 * 用户操作消息（kind=user_action）：kind 经 metadata.custom 带到渲染端，线程按它分派系统操作条样式
 * （与实时 thread.append 带的 metadata 一致，见 action-send.ts / thread.aui 的分派）。
 */
export function toReplayMessages(rows: readonly MessageView[]): ThreadMessageLike[] {
  const items: ThreadMessageLike[] = []
  for (const row of rows) {
    if (row.role === 'user') {
      items.push(
        row.kind === MESSAGE_KIND_USER_ACTION
          ? {
              id: row.id,
              role: 'user',
              content: row.content,
              metadata: { custom: { kind: MESSAGE_KIND_USER_ACTION } },
            }
          : { id: row.id, role: 'user', content: row.content },
      )
    } else {
      items.push(...(row.blocks?.length ? blocksToMessages(row) : flattenedReplay(row)))
    }
  }
  return items
}

/**
 * 老数据的拍平回放。逐行转换与整表一起转换等价：每行 assistant 都会产出自己的 assistant 记录，
 * 等着折叠的 reasoning 不会跨到下一行去。
 */
function flattenedReplay(row: MessageView): ThreadMessageLike[] {
  return decorateReplay(fromAgUiMessages(toAgUiHistory([row])), [row])
}
