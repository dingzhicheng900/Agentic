import { BadgeCheckIcon, UserRoundIcon } from 'lucide-react'
import { Avatar, AvatarFallback } from '@/components/ui/avatar'
import { Badge } from '@/components/ui/badge'
import { StateView } from '@/shared/ui/StateView'
import { formatRelativeTime } from '@/shared/lib/format'
import { adminCopy } from '../copy'
import type { AdminRole, AdminUser } from '../model/types'

/** 角色徽标：管理员带对勾图标，普通用户是描边徽标；文字直接说明角色，不只靠样式区分 */
export function RoleBadge({ role }: { role: AdminRole }) {
  return role === 'admin' ? (
    <Badge variant="secondary">
      <BadgeCheckIcon aria-hidden />
      {adminCopy.roleAdmin}
    </Badge>
  ) : (
    <Badge variant="outline">{adminCopy.roleMember}</Badge>
  )
}

/** 最近注册的用户：头像 + 显示名 / 用户名 / 邮箱 + 角色 + 注册时间 */
export function RecentUsers({ users }: { users: AdminUser[] }) {
  if (users.length === 0) {
    return <StateView tone="empty" icon={<UserRoundIcon />} title={adminCopy.usersEmpty} />
  }
  return (
    <ul className="flex flex-col">
      {users.map((user) => (
        <li
          key={user.id}
          className="hover:bg-accent/60 flex items-center gap-3 rounded-lg px-2 py-2 pointer-coarse:min-h-10"
        >
          <Avatar size="sm">
            <AvatarFallback>{user.displayName.slice(0, 1)}</AvatarFallback>
          </Avatar>
          <span className="min-w-0 flex-1">
            <span className="flex items-baseline gap-2">
              <span className="truncate text-sm font-medium">{user.displayName}</span>
              <span className="text-muted-foreground truncate text-xs">{user.username}</span>
            </span>
            <span className="text-muted-foreground block truncate text-xs">{user.email}</span>
          </span>
          <RoleBadge role={user.role} />
          <span
            className="text-muted-foreground hidden w-20 shrink-0 text-right text-xs tabular-nums sm:inline"
            title={new Date(user.createdAt).toLocaleString('zh-CN')}
          >
            {formatRelativeTime(user.createdAt)}
          </span>
        </li>
      ))}
    </ul>
  )
}
