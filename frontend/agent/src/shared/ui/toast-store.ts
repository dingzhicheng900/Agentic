import { create } from 'zustand'

/** info：中性提示；success：操作成功（对勾）；error：失败（删除红） */
export type ToastTone = 'info' | 'success' | 'error'
export type ToastItem = { id: number; text: string; tone: ToastTone }

let nextId = 1

type ToastState = {
  toasts: ToastItem[]
  /** 弹一条提示，ttl 毫秒后自动消失（0 表示常驻，需要手动关） */
  push: (text: string, tone?: ToastTone, ttl?: number) => number
  dismiss: (id: number) => void
}

export const useToastStore = create<ToastState>()((set, get) => ({
  toasts: [],

  push: (text, tone = 'info', ttl = 4000) => {
    const id = nextId++
    set({ toasts: [...get().toasts, { id, text, tone }] })
    if (ttl > 0) setTimeout(() => get().dismiss(id), ttl)
    return id
  },

  dismiss: (id) => set({ toasts: get().toasts.filter((toast) => toast.id !== id) }),
}))

/** 给非组件代码用（例如 http 层的 401 广播） */
export const pushToast = (text: string, tone: ToastTone = 'info', ttl?: number) =>
  useToastStore.getState().push(text, tone, ttl)
