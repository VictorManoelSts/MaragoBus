import { computed, reactive, ref, watch } from 'vue'
import { defineStore } from 'pinia'
import { httpErrorMessage, readApiJson } from '@maragobus/shared'
import { mockAuthAvailable } from '@maragobus/shared/auth/service'
import { useSessionStore } from '@maragobus/shared/auth/session'

interface BoardingPoint {
  pontoEmbarqueId: string | null
  pontoEmbarqueNome: string | null
  totalReservas: number
}

interface Faculty {
  faculdadeId: string | null
  faculdadeNome: string | null
  totalReservas: number
  pontosEmbarque: BoardingPoint[]
}

interface Summary {
  dataUtilizacao: string
  totalReservas: number
  quantidadeFaculdades: number
  faculdades: Faculty[]
}

export interface ConfirmedPassenger {
  reservaId: string
  alunoId: string
  alunoNome: string
  dataUtilizacao: string
  faculdadeId: string | null
  faculdadeNome: string | null
  pontoEmbarqueId: string | null
  pontoEmbarqueNome: string | null
}

interface PageMetadata {
  number: number
  totalPages: number
}

interface PassengerFilters {
  facultyId?: string
  pointId?: string
  page?: number
}

type Resource = 'summary' | 'passengers'

export const useDriverApiReservations = defineStore('driver-api-reservations', () => {
  const session = useSessionStore()
  const owner = computed(() => !mockAuthAvailable && session.user?.role === 'driver'
    && !session.user.passwordChangeRequired ? session.user.id : null)
  const summary = ref<Summary | null>(null)
  const passengers = ref<ConfirmedPassenger[]>([])
  const page = ref<PageMetadata>({ number: 0, totalPages: 0 })
  const loading = reactive({ summary: false, passengers: false })
  const errors = reactive({ summary: '', passengers: '' })
  const requests = { summary: 0, passengers: 0 }

  function reset() {
    requests.summary++
    requests.passengers++
    summary.value = null
    passengers.value = []
    page.value = { number: 0, totalPages: 0 }
    loading.summary = loading.passengers = false
    errors.summary = errors.passengers = ''
  }

  watch(owner, reset, { flush: 'sync' })

  async function read<T>(resource: Resource, path: string, apply: (data: T) => void) {
    if (!owner.value) return
    const current = ++requests[resource]
    loading[resource] = true
    errors[resource] = ''
    try {
      const data = await readApiJson<T>(await session.request(path))
      if (requests[resource] === current) apply(data)
    } catch (error) {
      if (requests[resource] === current) errors[resource] = httpErrorMessage(error)
    } finally {
      if (requests[resource] === current) loading[resource] = false
    }
  }

  function loadPassengers(date: string, filters: PassengerFilters = {}) {
    passengers.value = []
    const params = new URLSearchParams({ data: date, page: String(filters.page ?? 0), size: '10' })
    if (filters.facultyId) params.set('faculdadeId', filters.facultyId)
    if (filters.pointId) params.set('pontoEmbarqueId', filters.pointId)
    return read<{ content: ConfirmedPassenger[]; page: PageMetadata }>('passengers',
      '/api/motorista/reservas/passageiros?' + params, data => {
        passengers.value = data.content
        page.value = data.page
      })
  }

  async function load(date: string, filters: PassengerFilters = {}) {
    reset()
    if (!date || !owner.value) return
    const params = new URLSearchParams({ data: date })
    await Promise.all([
      read<Summary>('summary', '/api/motorista/reservas/resumo?' + params, data => { summary.value = data }),
      loadPassengers(date, filters),
    ])
  }

  return { owner, summary, passengers, page, loading, errors, load, loadPassengers }
})
