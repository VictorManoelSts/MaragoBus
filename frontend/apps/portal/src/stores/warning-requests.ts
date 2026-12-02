import { computed, shallowRef, watch } from 'vue'
import { defineStore } from 'pinia'
import { driverDemoEnabled } from '@maragobus/shared/auth/driver-demo'
import { isDemoDriver } from '@maragobus/shared/auth/mock-drivers'
import { useSessionStore } from '@maragobus/shared/auth/session'
import type { TravelDate } from '../types/reservation-availability'
import { useReservationsStore } from './reservations'

export const warningRequestLabels = {
  PENDENTE: 'Pendente',
  APROVADA: 'Aprovada',
  REJEITADA: 'Rejeitada',
} as const

interface WarningRequest {
  readonly id: string
  readonly reservationId: string
  readonly studentId: string
  readonly studentName?: string
  readonly travelDate: TravelDate
  readonly occurredAt?: TravelDate
  readonly driverId: string
  readonly demoDriver: boolean
  readonly reason: string
  readonly createdAt: string
  readonly status: keyof typeof warningRequestLabels
  readonly possibleDuplicate: boolean
}

export const useWarningRequestsStore = defineStore('warning-requests', () => {
  const reservations = useReservationsStore()
  const session = useSessionStore()
  const requests = shallowRef<WarningRequest[]>([])
  if (import.meta.env.DEV && !import.meta.env.PROD) {
    watch(driverDemoEnabled, active => {
      if (!active) requests.value = requests.value.filter(item => !isDemoDriver(item.driverId))
    }, { flush: 'sync' })
  }
  const driverId = computed(() => reservations.driver && !session.user?.passwordChangeRequired
    ? reservations.driver.id
    : undefined)
  const ownRequests = computed(() => Object.freeze(driverId.value
    ? requests.value.filter(item => item.driverId === driverId.value)
      .sort((left, right) => right.createdAt.localeCompare(left.createdAt))
    : []))
  let fallbackId = 0

  function similarDescription(left: string, right: string) {
    const normalize = (value: string) => value.normalize('NFD').replace(/[\u0300-\u036f]/g, '')
      .toLocaleLowerCase('pt-BR').replace(/[^\p{L}\p{N}\s]/gu, ' ').trim().split(/\s+/).filter(Boolean)
    const normalizedLeft = normalize(left)
    const normalizedRight = normalize(right)
    if (!normalizedLeft.length || !normalizedRight.length) return false
    if (normalizedLeft.join(' ') === normalizedRight.join(' ')) return true
    const leftWords = new Set(normalizedLeft.filter(token => token.length > 2))
    const rightWords = new Set(normalizedRight.filter(token => token.length > 2))
    if (!leftWords.size || !rightWords.size) return false
    const sharedWords = [...leftWords].filter(word => rightWords.has(word)).length
    return sharedWords / new Set([...leftWords, ...rightWords]).size >= 0.7
  }

  function create(reservationId: string, reason: string, occurredAt?: TravelDate) {
    const owner = driverId.value
    if (!owner) return { status: 'driver-required' } as const
    const trimmedReason = reason.trim()
    if (!trimmedReason) return { status: 'reason-required' } as const
    const reservation = reservations.findDriverReservationForWarning(reservationId)
    if (!reservation) return { status: 'reservation-unavailable' } as const
    const occurrenceDate = occurredAt === undefined ? reservation.travelDate : occurredAt.trim()
    const parsedOccurrenceDate = new Date(`${occurrenceDate}T00:00:00.000Z`)
    if (!/^\d{4}-\d{2}-\d{2}$/.test(occurrenceDate) || Number.isNaN(parsedOccurrenceDate.getTime()) ||
      parsedOccurrenceDate.toISOString().slice(0, 10) !== occurrenceDate) {
      return { status: 'occurrence-date-required' } as const
    }
    const matches = (item: WarningRequest) => item.studentId === reservation.studentId
      && item.demoDriver === reservations.demoDriver
      && (item.occurredAt ?? item.travelDate) === occurrenceDate
      && (item.status === 'PENDENTE' || item.status === 'APROVADA')
      && similarDescription(item.reason, trimmedReason)
    const possibleDuplicate = requests.value.some(matches)
    if (possibleDuplicate) {
      requests.value = requests.value.map(item => matches(item)
        ? Object.freeze({ ...item, possibleDuplicate: true })
        : item)
    }

    const request: WarningRequest = Object.freeze({
      ...reservation,
      id: globalThis.crypto?.randomUUID?.() ?? `demo-warning-request-${++fallbackId}`,
      reservationId,
      occurredAt: occurrenceDate,
      demoDriver: reservations.demoDriver,
      driverId: owner,
      reason: trimmedReason,
      createdAt: new Date().toISOString(),
      status: 'PENDENTE',
      possibleDuplicate,
    })
    requests.value = [request, ...requests.value]
    return { status: 'created', request } as const
  }

  return { driverId, ownRequests, create }
})
