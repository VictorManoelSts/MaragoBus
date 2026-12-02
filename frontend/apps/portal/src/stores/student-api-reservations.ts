import { computed, reactive, ref, watch } from 'vue'
import { defineStore } from 'pinia'
import { ApiSessionError } from '@maragobus/shared/auth/api-session'
import { mockAuthAvailable } from '@maragobus/shared/auth/service'
import { useSessionStore } from '@maragobus/shared/auth/session'

export type StudentReservationView = 'home' | 'history' | 'receipt' | 'profile'

interface StudentProfile {
  id: string
  nome: string
  email: string
  telefone: string
  perfilAluno: {
    faculdadeNome: string | null
    cursoNome: string | null
    semestreAtual: number | null
    pontoEmbarquePadraoId: string | null
    pontoEmbarquePadraoNome: string | null
  } | null
}

interface ReservationConfirmation {
  dataUtilizacao: string
  statusReserva: string
}

export interface StudentReservation extends ReservationConfirmation {
  id: string
  pontoEmbarqueId: string
  pontoEmbarqueNome: string | null
  faculdadeNome: string | null
  cursoNome: string | null
  dataHoraCancelamento: string | null
}

interface ReservationPanel {
  reservaAtual: StudentReservation | null
  proximaReserva: ReservationConfirmation | null
}

interface ReservationPage {
  content: StudentReservation[]
  page: { number: number; totalPages: number }
}

type Resource = 'profile' | 'panel' | 'history'

function asReservationError(status: number, detail?: string) {
  switch (status) {
    case 401: return 'Sessão expirada. Entre novamente.'
    case 403: return 'Você não tem permissão para realizar esta operação.'
    case 409: return detail || 'A operação não está disponível para esta reserva.'
    case 0: return 'Não foi possível estabelecer conexão com a API. Tente novamente.'
    default: return 'Não foi possível concluir a operação de reservas. Tente novamente.'
  }
}

export const useStudentApiReservations = defineStore('student-api-reservations', () => {
  const session = useSessionStore()
  const owner = computed(() => !mockAuthAvailable && session.user?.role === 'student'
    && !session.user.passwordChangeRequired ? session.user.id : null)
  const profile = ref<StudentProfile | null>(null)
  const panel = ref<ReservationPanel | null>(null)
  const history = ref<StudentReservation[]>([])
  const page = ref({ number: 0, totalPages: 0 })
  const loading = reactive({ profile: false, panel: false, history: false })
  const errors = reactive({ profile: '', panel: '', history: '' })
  const action = ref<'create' | 'cancel' | null>(null)
  const actionError = ref('')
  const reads = new Map<Resource, symbol>()
  let generation = 0

  watch(owner, () => {
    generation++
    reads.clear()
    profile.value = null
    panel.value = null
    history.value = []
    page.value = { number: 0, totalPages: 0 }
    action.value = null
    actionError.value = ''
    for (const resource of ['profile', 'panel', 'history'] as const) {
      loading[resource] = false
      errors[resource] = ''
    }
  }, { flush: 'sync' })

  async function request<T>(path: string, init?: RequestInit): Promise<T> {
    const response = await session.request(path, init)
    if (response.ok) return response.json() as Promise<T>
    const problem = await response.json().catch(() => null)
    throw new ApiSessionError(response.status, asReservationError(response.status,
      typeof problem?.detail === 'string' ? problem.detail : undefined))
  }

  function errorMessage(error: unknown) {
    if (error instanceof ApiSessionError) {
      return error.status === 409 ? error.message : asReservationError(error.status)
    }
    return asReservationError(error instanceof SyntaxError ? 502 : 0)
  }

  async function read<T>(resource: Resource, path: string, apply: (data: T) => void) {
    if (!owner.value) return
    const key = Symbol(resource)
    reads.set(resource, key)
    loading[resource] = true
    errors[resource] = ''
    try {
      const data = await request<T>(path)
      if (reads.get(resource) === key) apply(data)
    } catch (error) {
      if (reads.get(resource) === key) errors[resource] = errorMessage(error)
    } finally {
      if (reads.get(resource) === key) loading[resource] = false
    }
  }

  const loadProfile = () => read<StudentProfile>('profile', '/api/alunos/me/perfil', data => { profile.value = data })
  const loadPanel = () => read<ReservationPanel>('panel', '/api/reservas/atual', data => { panel.value = data })

  function loadHistory(number = 0) {
    return read<ReservationPage>('history', `/api/reservas/historico?page=${number}&size=10`, data => {
      history.value = data.content
      page.value = data.page
    })
  }

  async function load(view: StudentReservationView) {
    if (view === 'home') await Promise.all([loadProfile(), loadPanel()])
    else if (view === 'profile') await loadProfile()
    else if (view === 'receipt') await loadPanel()
    else await loadHistory(page.value.number)
  }

  async function mutate(kind: 'create' | 'cancel', path: string, init: RequestInit, requestedPoint?: string) {
    if (!owner.value || action.value) return false
    const current = generation
    action.value = kind
    actionError.value = ''
    try {
      const saved = await request<StudentReservation>(path, init)
      if (current !== generation) return false
      history.value = history.value.map(item => item.id === saved.id ? saved : item)
      if (kind === 'cancel' && panel.value) {
        if (panel.value.reservaAtual?.id === saved.id) panel.value.reservaAtual = null
        if (panel.value.proximaReserva?.dataUtilizacao === saved.dataUtilizacao) panel.value.proximaReserva = null
      }
      await Promise.all([loadPanel(), loadHistory(kind === 'create' ? 0 : page.value.number)])
      if (current !== generation) return false
      if (requestedPoint && saved.statusReserva === 'CONFIRMADA' && saved.pontoEmbarqueId !== requestedPoint) {
        actionError.value = 'A reserva está confirmada com outro ponto. Para escolher outro ponto, use a alteração de ponto da reserva.'
        return false
      }
      return true
    } catch (error) {
      if (current === generation) actionError.value = errorMessage(error)
      return false
    } finally {
      if (current === generation) action.value = null
    }
  }

  async function create() {
    const pontoEmbarqueId = profile.value?.perfilAluno?.pontoEmbarquePadraoId
    if (!pontoEmbarqueId) {
      actionError.value = 'Seu perfil não tem um ponto de embarque padrão.'
      return false
    }
    return mutate('create', '/api/reservas', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ pontoEmbarqueId }),
    }, pontoEmbarqueId)
  }

  function cancel(id: string) {
    return mutate('cancel', `/api/reservas/${encodeURIComponent(id)}/cancelamento`, { method: 'POST' })
  }

  return { profile, panel, history, page, loading, errors, action, actionError, load, loadHistory, create, cancel }
})
