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
  const sessionRevision = ref(0)
  const pendingReadIds = ref(new Set<string>())
  let latestRefresh = 0
  // Preserva confirmações recebidas enquanto a listagem atual está em andamento.
  const confirmedDuringRefresh = new Map<string, Pick<StudentNotificationItem, 'read' | 'readAt'>>()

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

  // A demonstração suspende a conta simulada comum e restaura seus dados ao sair.
  let regularStudentId = studentDemoSelection() ? undefined : studentId.value
  watch(studentId, id => {
    if (!studentDemoSelection() && id !== regularStudentId) {
      regularStudentId = id
      regularReadIds.value = []
    }
  }, { flush: 'sync' })

  watch([studentId, () => demo.scenario, () => session.pending], () => {
    sessionRevision.value++
    apiItems.value = []
    pendingReadIds.value.clear()
    confirmedDuringRefresh.clear()
    loading.value = false
    error.value = null
  }, { immediate: true, flush: 'sync' })

  async function refresh() {
    if (!studentId.value || session.pending || isDemoMode.value) return
    const revision = sessionRevision.value
    const request = ++latestRefresh
    const isCurrent = () => revision === sessionRevision.value && request === latestRefresh
    confirmedDuringRefresh.clear()
    loading.value = true
    error.value = null
    try {
      const page = await client.listarParaAluno({ page: 0, size: 50 })
      if (!isCurrent()) return
      apiItems.value = page.content.map(item => ({
        ...mapApiNotice(item),
        ...confirmedDuringRefresh.get(item.id),
      }))
    } catch (err) {
      if (!isCurrent()) return
      if (!injectedClient) {
        apiItems.value = []
        error.value = null
      } else {
        error.value = resolveErrorMessage(err, 'Não foi possível carregar os avisos.')
      }
    } finally {
      if (isCurrent()) {
        loading.value = false
        confirmedDuringRefresh.clear()
      }
    }
  }

  watch(sessionRevision, () => {
    void refresh()
  }, { immediate: true })

  const notifications = computed<StudentNotificationItem[]>(() => {
    if (!studentId.value || session.pending) return []
    if (isDemoMode.value) {
      const demoNotices = [...getDemonstrationNotices(studentId.value)]
        .sort((left, right) => right.publishedAt.localeCompare(left.publishedAt))
      return demoNotices.map(notice => ({
        ...notice,
        read: readIds.value.includes(notice.id),
      }))
    }
    return apiItems.value
      .map(item => pendingReadIds.value.has(item.id) ? { ...item, read: true } : item)
      .sort((left, right) => right.publishedAt.localeCompare(left.publishedAt))
  })

  const unreadCount = computed(() => notifications.value.filter(notice => !notice.read).length)

  async function markApiNotice(id: string, revision: number, fallback: string) {
    pendingReadIds.value.add(id)
    try {
      const updated = await client.marcarComoLido(id)
      if (revision !== sessionRevision.value) return
      const reading = { read: updated.lido, readAt: updated.dataHoraLeitura }
      if (loading.value) confirmedDuringRefresh.set(id, reading)
      apiItems.value = apiItems.value.map(item => item.id === id ? { ...item, ...reading } : item)
    } catch (err) {
      if (revision === sessionRevision.value) error.value = resolveErrorMessage(err, fallback)
    } finally {
      if (revision === sessionRevision.value) pendingReadIds.value.delete(id)
    }
  }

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
    await markApiNotice(id, sessionRevision.value, 'Não foi possível marcar o aviso como lido.')
  }

  async function markAllAsRead() {
    const unread = notifications.value.filter(notice => !notice.read)
    if (!unread.length) return

    if (isDemoMode.value) {
      readIds.value = notifications.value.map(notice => notice.id)
      return
    }

    error.value = null
    const revision = sessionRevision.value
    await Promise.all(unread.map(item =>
      markApiNotice(item.id, revision, 'Não foi possível marcar todos os avisos como lidos.')))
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

