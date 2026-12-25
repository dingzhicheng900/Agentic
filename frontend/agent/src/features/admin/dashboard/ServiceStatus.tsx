import { ServerIcon } from 'lucide-react'
import { StateView } from '@/shared/ui/StateView'
import { cn } from '@/lib/utils'
import { adminCopy } from '../copy'
import type { ServiceState } from '../model/types'

/**
 * 服务状态：小圆点 + 服务名 + 说明 + 状态文字。
 * 正常是完成色的圆点，未启用是铅笔线的灰色圆点——都不铺底，也不算故障；状态同时用文字写明。
 */
export function ServiceStatus({ services }: { services: ServiceState[] }) {
  if (services.length === 0) {
    return <StateView tone="empty" icon={<ServerIcon />} title={adminCopy.serviceEmpty} />
  }

  return (
    <ul className="flex flex-col">
      {services.map((service) => (
        <li
          key={service.name}
          className="hover:bg-accent/60 flex items-center gap-3 rounded-lg px-2 py-2 pointer-coarse:min-h-10"
        >
          <span
            aria-hidden="true"
            className={cn(
              'size-2 shrink-0 rounded-full',
              service.state === 'ok' ? 'bg-ok' : 'bg-rail',
            )}
          />
          <span className="min-w-0 flex-1 truncate text-sm">{service.name}</span>
          <span className="text-muted-foreground hidden min-w-0 truncate text-xs md:inline">
            {service.detail}
          </span>
          <span className="text-muted-foreground w-12 shrink-0 text-right text-xs">
            {service.state === 'ok' ? adminCopy.serviceOk : adminCopy.serviceOff}
          </span>
        </li>
      ))}
    </ul>
  )
}
