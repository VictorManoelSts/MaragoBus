import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { computed } from 'vue'
import { useSessionStore } from '@maragobus/shared/auth/session'
import { setMockSession } from '../../../packages/shared/tests/auth-fixture'
import { getMockReservationForm } from '../src/mocks/reservation-form'
import { useReservationsStore } from '../src/stores/reservations'
import { useCollegeDistributionsStore } from '../src/stores/college-distributions'

const travelDate = '2026-11-16'

function confirmReservation(college: string, id: string) {
  const session = useSessionStore()
  session.user = { id, name: `Aluno ${id}`, role: 'student' }
  const result = useReservationsStore().confirm({
    travelDate,
    context: { ...getMockReservationForm(id), college },
    boardingPointId: 'demo-center',
    closures: [],
  })
  if (result.status !== 'confirmed') throw new Error(result.status)
  return result.reservation
}

async function seedReservations() {
  await setMockSession('student')
  confirmReservation('Faculdade A', 'aluno-a')
  confirmReservation('Faculdade A', 'aluno-b')
  confirmReservation('Faculdade B', 'aluno-c')
  await setMockSession('driver')
}

describe('Store da distribuição de faculdades', () => {
  beforeEach(async () => {
    vi.useFakeTimers()
    vi.setSystemTime(new Date('2026-11-16T13:00:00.000Z'))
    await seedReservations()
    const session = useSessionStore()
    const author = session.user
    useCollegeDistributionsStore()
    session.user = { id: 'driver-a', name: 'Motorista A', role: 'driver' }
    session.user = { id: 'driver-b', name: 'Motorista B', role: 'driver' }
    session.user = author
    vi.setSystemTime(new Date('2026-11-16T14:00:00.000Z'))
  })

  afterEach(() => vi.useRealTimers())

  it('cria um único rascunho na primeira atribuição e recusa atribuição duplicada', () => {
    const store = useCollegeDistributionsStore()
    const driver = { id: 'driver-a', name: 'Motorista A', role: 'driver' as const }
    expect(store.getDistribution(travelDate)).toBeUndefined()
    expect(store.transfer(travelDate, 'Faculdade A', driver)).toBe('not-found')
    expect(store.assign(travelDate, 'Faculdade A', driver, true)).toBe('assigned')
    expect(store.assign(travelDate, 'Faculdade A', driver, true)).toBe('already-assigned')
    expect(store.getDistribution(travelDate)).toMatchObject({
      travelDate, status: 'RASCUNHO', totalStudents: 3,
      colleges: [
        { college: 'Faculdade A', studentCount: 2, driver: { id: driver.id, name: driver.name } },
        { college: 'Faculdade B', studentCount: 1, driver: null },
      ],
      history: [
        { type: 'created', author: { id: 'mock-driver-test' }, at: '2026-11-16T14:00:00.000Z' },
        { type: 'assigned', college: 'Faculdade A', driver: { id: driver.id, name: driver.name } },
      ],
    })
  })

  it('permite alterações apenas a motoristas e entre 11h e meia-noite em Maceió', async () => {
    const store = useCollegeDistributionsStore()
    vi.setSystemTime(new Date('2026-11-16T13:59:59.999Z'))
    const driver = { id: 'driver-a', name: 'Motorista A', role: 'driver' as const }
    expect(store.assign(travelDate, 'Faculdade A', driver, true)).toBe('outside-window')
    vi.setSystemTime(new Date('2026-11-16T14:00:00.000Z'))
    expect(store.assign(travelDate, 'Faculdade A', driver, true)).toBe('assigned')
    await setMockSession('student')
    expect(store.assign(travelDate, 'Faculdade B', driver, true)).toBe('driver-required')
    await setMockSession('admin')
    expect(store.publish(travelDate)).toBe('driver-required')
    useSessionStore().user = null
    expect(store.reopen(travelDate)).toBe('driver-required')
    await setMockSession('driver')
    vi.setSystemTime(new Date('2026-11-17T02:59:59.999Z'))
    expect(store.assign(travelDate, 'Faculdade B', driver, true)).toBe('assigned')
    vi.setSystemTime(new Date('2026-11-17T03:00:00.000Z'))
    expect(store.remove(travelDate, 'Faculdade A')).toBe('outside-window')
  })

  it('atribui, remove e transfere faculdades sem duplicar motoristas', () => {
    const store = useCollegeDistributionsStore()
    const driverA = { id: 'driver-a', name: 'Motorista A', role: 'driver' as const }
    const driverB = { id: 'driver-b', name: 'Motorista B', role: 'driver' as const }
    expect(store.assign(travelDate, 'Faculdade ausente', driverA, true)).toBe('college-not-found')
    expect(store.getDistribution(travelDate)).toBeUndefined()
    expect(store.assign(travelDate, 'Faculdade A', driverA, true)).toBe('assigned')
    expect(store.assign(travelDate, 'Faculdade A', driverB)).toBe('already-assigned')
    expect(store.transfer(travelDate, 'Faculdade A', driverA)).toBe('same-driver')
    expect(store.transfer(travelDate, 'Faculdade A', driverB)).toBe('transferred')
    expect(store.remove(travelDate, 'Faculdade A')).toBe('removed')
    expect(store.remove(travelDate, 'Faculdade A')).toBe('not-assigned')
    expect(store.getDistribution(travelDate)?.colleges[0]?.driver).toBeNull()
  })

  it('publica apenas com todas as faculdades atribuídas e permite reabrir no mesmo dia', () => {
    const store = useCollegeDistributionsStore()
    const driver = { id: 'driver-a', name: 'Motorista A', role: 'driver' as const }
    expect(store.publish(travelDate)).toBe('unassigned-colleges')
    expect(store.getDistribution(travelDate)).toBeUndefined()
    store.assign(travelDate, 'Faculdade A', driver, true)
    expect(store.publish(travelDate)).toBe('unassigned-colleges')
    store.assign(travelDate, 'Faculdade B', driver)
    expect(store.publish(travelDate)).toBe('published')
    expect(store.getDistribution(travelDate)?.status).toBe('PUBLICADA')
    expect(store.assign(travelDate, 'Faculdade A', driver)).toBe('not-draft')
    expect(store.reopen(travelDate)).toBe('reopened')
    expect(store.getDistribution(travelDate)?.status).toBe('RASCUNHO')
  })

  it('publica data vazia sem rascunho na janela e preserva autorização e histórico', async () => {
    const store = useCollegeDistributionsStore()
    const emptyDate = '2026-11-17'
    vi.setSystemTime(new Date('2026-11-17T13:59:59.999Z'))
    expect(store.publish(emptyDate)).toBe('outside-window')
    vi.setSystemTime(new Date('2026-11-17T14:00:00.000Z'))
    await setMockSession('student')
    expect(store.publish(emptyDate)).toBe('driver-required')
    await setMockSession('driver')
    expect(store.getDistribution(emptyDate)).toBeUndefined()
    expect(store.publish(travelDate)).toBe('outside-window')
    expect(store.publish(emptyDate)).toBe('published')
    expect(store.publish(emptyDate)).toBe('not-draft')
    expect(store.getDistribution(emptyDate)?.history.map(change => change.type)).toEqual(['created', 'published'])
    vi.setSystemTime(new Date('2026-11-18T03:00:00.000Z'))
    expect(store.publish(emptyDate)).toBe('outside-window')
    expect(store.reopen(emptyDate)).toBe('outside-window')
    expect(store.getDistribution(emptyDate)?.status).toBe('PUBLICADA')
    expect(store.publish('2026-11-18')).toBe('outside-window')
  })

  it('congela os totais publicados, revalida cancelamentos e preserva versões ao republicar', () => {
    const distributions = useCollegeDistributionsStore()
    const reservations = useReservationsStore()
    const driver = { id: 'driver-a', name: 'Motorista A', role: 'driver' as const }
    distributions.assign(travelDate, 'Faculdade A', driver, true)
    distributions.assign(travelDate, 'Faculdade B', driver)
    distributions.publish(travelDate)
    const publication = distributions.getPublications(travelDate)[0]!
    expect(publication).toMatchObject({ version: 1, totalStudents: 3 })
    expect(Object.isFrozen(publication)).toBe(true)
    expect(Object.isFrozen(publication.colleges)).toBe(true)
    expect(Object.isFrozen(publication.colleges[0])).toBe(true)
    expect(Object.isFrozen(publication.colleges[0]?.driver)).toBe(true)
    const distribution = computed(() => distributions.getDistribution(travelDate))
    expect(distribution.value?.colleges[0]).toMatchObject({
      studentCount: 2, driver: { id: driver.id, name: driver.name },
    })
    useSessionStore().user = { id: 'aluno-a', name: 'Aluno aluno-a', role: 'student' }
    expect(reservations.cancel(reservations.studentReservations[0]!.id)).toBe('cancelled')
    expect(distribution.value).toBeUndefined()
    useSessionStore().user = driver
    expect(distribution.value?.colleges[0]).toMatchObject({
      studentCount: 2, driver: { id: driver.id, name: driver.name },
    })
    useSessionStore().user = { id: 'aluno-b', name: 'Aluno aluno-b', role: 'student' }
    expect(reservations.cancel(reservations.studentReservations[0]!.id)).toBe('cancelled')
    expect(distribution.value).toBeUndefined()
    useSessionStore().user = driver
    expect(distributions.getOrganization(travelDate, new Date()).needsRevalidation).toBe(true)
    expect(distribution.value).toMatchObject({ status: 'PUBLICADA', totalStudents: 3 })
    expect(distributions.reopen(travelDate)).toBe('reopened')
    expect(distributions.getOrganization(travelDate, new Date()).publication).toBe(publication)
    expect(distribution.value?.colleges).toContainEqual({
      college: 'Faculdade A', studentCount: 0, driver: { id: driver.id, name: driver.name },
    })
    expect(distributions.remove(travelDate, 'Faculdade A')).toBe('removed')
    expect(publication.colleges[0]).toMatchObject({ studentCount: 2, driver: { id: driver.id } })
    expect(distributions.publish(travelDate)).toBe('published')
    expect(distributions.getPublications(travelDate)).toEqual([
      publication, expect.objectContaining({ version: 2, totalStudents: 1, author: { id: driver.id, name: driver.name } }),
    ])
    expect(distributions.getOrganization(travelDate, new Date()).needsRevalidation).toBe(false)
  })

  it('exige atribuir uma nova faculdade antes de republicar', () => {
    const store = useCollegeDistributionsStore()
    const session = useSessionStore()
    const driver = session.user!
    store.assign(travelDate, 'Faculdade A', driver, true)
    store.assign(travelDate, 'Faculdade B', driver)
    expect(store.publish(travelDate)).toBe('published')
    vi.setSystemTime(new Date('2026-11-16T13:59:59.999Z'))
    confirmReservation('Faculdade C', 'aluno-d')
    session.user = driver
    vi.setSystemTime(new Date('2026-11-16T14:00:00.000Z'))
    expect(store.getOrganization(travelDate, new Date()).needsRevalidation).toBe(true)
    expect(store.reopen(travelDate)).toBe('reopened')
    expect(store.publish(travelDate)).toBe('unassigned-colleges')
    expect(store.assign(travelDate, 'Faculdade C', driver)).toBe('assigned')
    expect(store.publish(travelDate)).toBe('published')
  })

  it('valida o cadastro demonstrativo do responsável e a perda de elegibilidade', () => {
    const store = useCollegeDistributionsStore()
    const session = useSessionStore()
    const author = session.user!
    expect(store.assign(travelDate, 'Faculdade A', { ...author, id: 'desconhecido' }, true)).toBe('invalid-driver')
    expect(store.assign(travelDate, 'Faculdade A', { id: 'driver-a', name: 'Motorista A', role: 'driver' }, true)).toBe('assigned')
    expect(store.assign(travelDate, 'Faculdade B', author)).toBe('assigned')
    expect(store.publish(travelDate)).toBe('published')
    session.user = { id: 'driver-a', name: 'Motorista A', role: 'driver', passwordChangeRequired: true }
    expect(store.reopen(travelDate)).toBe('driver-required')
    session.user = author
    expect(store.getOrganization(travelDate, new Date()).needsRevalidation).toBe(true)
    expect(store.reopen(travelDate)).toBe('reopened')
    expect(store.getOrganization(travelDate, new Date()).canPublish).toBe(false)
    expect(store.publish(travelDate)).toBe('invalid-driver')
    expect(store.transfer(travelDate, 'Faculdade A', author)).toBe('transferred')
    vi.setSystemTime(new Date('2026-11-17T02:59:59.999Z'))
    expect(store.publish(travelDate)).toBe('published')
    vi.setSystemTime(new Date('2026-11-17T03:00:00.000Z'))
    expect(store.reopen(travelDate)).toBe('outside-window')
  })

  it('protege as consultas por papel e restaura o acesso compartilhado entre motoristas', async () => {
    const distributions = useCollegeDistributionsStore()
    const reservations = useReservationsStore()
    const session = useSessionStore()
    const driver = { id: 'driver-a', name: 'Motorista A', role: 'driver' as const }
    expect(distributions.assign(travelDate, 'Faculdade A', driver, true)).toBe('assigned')
    const distribution = computed(() => distributions.getDistribution(travelDate))
    const counts = computed(() => reservations.countConfirmedByCollege(travelDate))
    const expectedDistribution = distribution.value
    const expectedCounts = new Map([['Faculdade A', 2], ['Faculdade B', 1]])
    expect(expectedDistribution).toMatchObject({ status: 'RASCUNHO', totalStudents: 3 })
    expect(counts.value).toEqual(expectedCounts)

    const expectDenied = () => {
      expect(distribution.value).toBeUndefined()
      expect(counts.value.size).toBe(0)
    }

    session.logout()
    expectDenied()
    await setMockSession('student')
    expectDenied()
    await setMockSession('admin')
    expectDenied()

    session.user = { id: 'driver-b', name: 'Motorista B', role: 'driver' }
    expect(distribution.value).toEqual(expectedDistribution)
    expect(counts.value).toEqual(expectedCounts)
  })

  it('preserva histórico com autor, instante e natureza da alteração', () => {
    const store = useCollegeDistributionsStore()
    const driverA = { id: 'driver-a', name: 'Motorista A', role: 'driver' as const }
    const driverB = { id: 'driver-b', name: 'Motorista B', role: 'driver' as const }
    store.assign(travelDate, 'Faculdade A', driverA, true)
    vi.setSystemTime(new Date('2026-11-16T15:00:00.000Z'))
    store.transfer(travelDate, 'Faculdade A', driverB)
    const history = store.getDistribution(travelDate)?.history
    expect(history?.map(item => item.type)).toEqual(['created', 'assigned', 'transferred'])
    expect(history?.every(item => item.author.id === 'mock-driver-test' && Number.isFinite(Date.parse(item.at)))).toBe(true)
    expect(history?.[2]).toMatchObject({ at: '2026-11-16T15:00:00.000Z' })
  })

  it('reconhece o mesmo estado da store por dois motoristas e protege datas anteriores', async () => {
    const store = useCollegeDistributionsStore()
    store.assign(travelDate, 'Faculdade B', { id: 'driver-a', name: 'Motorista A', role: 'driver' as const }, true)
    await setMockSession('driver')
    useSessionStore().user = { id: 'outro-motorista', name: 'Outro motorista', role: 'driver' }
    expect(store.getDistribution(travelDate)?.travelDate).toBe(travelDate)
    expect(store.assign(travelDate, 'Faculdade A', { id: 'outro-motorista', name: 'Outro motorista', role: 'driver' })).toBe('assigned')
    expect(store.getDistribution(travelDate)?.history.map(change => change.author.id))
      .toEqual(['mock-driver-test', 'mock-driver-test', 'outro-motorista'])
    vi.setSystemTime(new Date('2026-11-17T14:00:00.000Z'))
    expect(store.remove(travelDate, 'Faculdade A')).toBe('outside-window')
    expect(store.getDistribution(travelDate)?.colleges[0]?.driver?.id).toBe('outro-motorista')
  })
})
