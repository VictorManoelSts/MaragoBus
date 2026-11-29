import { computed, getCurrentInstance, inject, ref, watch } from 'vue'
import { defineStore } from 'pinia'
import { AvisosApiError, type AvisoAlunoResponse, type EscopoAviso } from '@maragobus/shared'
import { studentDemoSelection } from '@maragobus/shared/auth/student-demo'
import { useSessionStore } from '@maragobus/shared/auth/session'
import { getDemonstrationNotices } from '../mocks/student-notifications'
import { createPortalAvisosClient, portalAvisosServiceKey } from '../services/avisos'
import { useStudentDemoStore } from './student-demo'

export interface StudentNotificationItem {
  id: string
  title: string
  message: string
  publishedAt: string
  read: boolean
  scope?: EscopoAviso
  collegeName?: string | null
  readAt?: string | null
}

function mapApiNotice(item: AvisoAlunoResponse): StudentNotificationItem {
  return {
    id: item.id,
    title: item.titulo,
    message: item.conteudo,
    publishedAt: item.dataHoraPublicacao,
    read: item.lido,
    scope: item.escopo,
    collegeName: item.faculdadeDestinoNome,
    readAt: item.dataHoraLeitura,
  }
}

function resolveErrorMessage(err: unknown, fallback: string): string {
  if (err instanceof AvisosApiError) return err.detail || err.message || fallback
  if (err instanceof Error && err.message) return err.message
  return fallback
}

export const useStudentNotificationsStore = defineStore('student-notifications', () => {
  const injectedClient = getCurrentInstance() ? inject(portalAvisosServiceKey, undefined) : undefined
  const client = injectedClient ?? createPortalAvisosClient()
  const session = useSessionStore()
  const studentId = computed(() =>
    session.authenticated && session.user?.role === 'student' ? session.user.id : undefined)
  const demo = useStudentDemoStore()
  const isDemoMode = computed(() => Boolean(demo.scenario) || studentId.value === 'mock-student-test')

  const regularReadIds = ref<string[]>([])
  const demoReadIds = ref<string[]>([])
  const apiItems = ref<StudentNotificationItem[]>([])
  const loading = ref(false)
  const error = ref<string | null>(null)

  const readIds = computed({
    get: () => (demo.scenario ? demoReadIds.value : regularReadIds.value),
    set: ids => {
      const target = demo.scenario ? demoReadIds : regularReadIds
      target.value = ids
    },
  })

  watch(() => demo.scenario, scenario => {
    demoReadIds.value = [...(scenario?.readNoticeIds ?? [])]
  }, { immediate: true, flush: 'sync' })

  let regularStudentId = studentDemoSelection() ? undefined : studentId.value
  watch(studentId, id => {
    if (!studentDemoSelection() && id !== regularStudentId) {
      regularStudentId = id
      regularReadIds.value = []
      apiItems.value = []
      error.value = null
    }
  }, { flush: 'sync' })

  async function refresh() {
    if (!studentId.value || isDemoMode.value) {
      apiItems.value = []
      error.value = null
      loading.value = false
      return
    }
    loading.value = true
    error.value = null
    try {
      const page = await client.listarParaAluno({ page: 0, size: 50 })
      apiItems.value = page.content.map(mapApiNotice)
    } catch (err) {
      if (!injectedClient) {
        apiItems.value = []
        error.value = null
      } else {
        error.value = resolveErrorMessage(err, 'Não foi possível carregar os avisos.')
      }
    } finally {
      loading.value = false
    }
  }

  watch([studentId, isDemoMode], () => {
    void refresh()
  }, { immediate: true })

  const notifications = computed<StudentNotificationItem[]>(() => {
    if (!studentId.value) return []
    if (isDemoMode.value) {
      const demoNotices = [...getDemonstrationNotices(studentId.value)]
        .sort((left, right) => right.publishedAt.localeCompare(left.publishedAt))
      return demoNotices.map(notice => ({
        ...notice,
        read: readIds.value.includes(notice.id),
      }))
    }
    return [...apiItems.value].sort((left, right) => right.publishedAt.localeCompare(left.publishedAt))
  })

  const unreadCount = computed(() => notifications.value.filter(notice => !notice.read).length)

  async function markAsRead(id: string) {
    const target = notifications.value.find(notice => notice.id === id)
    if (!target || target.read) return

    if (isDemoMode.value) {
      if (!readIds.value.includes(id)) {
        readIds.value = [...readIds.value, id]
      }
      return
    }

    error.value = null
    apiItems.value = apiItems.value.map(item => item.id === id ? { ...item, read: true } : item)
    try {
      const updated = await client.marcarComoLido(id)
      apiItems.value = apiItems.value.map(item => item.id === id ? mapApiNotice(updated) : item)
    } catch (err) {
      apiItems.value = apiItems.value.map(item => item.id === id ? { ...item, read: false } : item)
      error.value = resolveErrorMessage(err, 'Não foi possível marcar o aviso como lido.')
    }
  }

  async function markAllAsRead() {
    const unread = notifications.value.filter(notice => !notice.read)
    if (!unread.length) return

    if (isDemoMode.value) {
      readIds.value = notifications.value.map(notice => notice.id)
      return
    }

    error.value = null
    const unreadIds = new Set(unread.map(item => item.id))
    const previous = apiItems.value.map(item => ({ ...item }))
    apiItems.value = apiItems.value.map(item => unreadIds.has(item.id) ? { ...item, read: true } : item)

    try {
      const results = await Promise.all(unread.map(item => client.marcarComoLido(item.id)))
      const mappedById = new Map(results.map(res => [res.id, mapApiNotice(res)]))
      apiItems.value = apiItems.value.map(item => mappedById.get(item.id) ?? item)
    } catch (err) {
      apiItems.value = previous
      error.value = resolveErrorMessage(err, 'Não foi possível marcar todos os avisos como lidos.')
    }
  }

  return {
    readIds,
    notifications,
    unreadCount,
    loading,
    error,
    refresh,
    markAsRead,
    markAllAsRead,
  }
})

