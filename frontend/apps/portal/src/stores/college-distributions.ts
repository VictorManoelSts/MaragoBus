import { defineStore } from 'pinia'
import { computed, shallowReactive, watch } from 'vue'
import { isSessionUser, type SessionUser } from '@maragobus/shared/auth/contracts'
import { driverDemoEnabled } from '@maragobus/shared/auth/driver-demo'
import { isDemoDriver, listMockDrivers } from '@maragobus/shared/auth/mock-drivers'
import { useSessionStore } from '@maragobus/shared/auth/session'
import type {
  CollegeAllocation, CollegeDistribution, DistributionChange, DistributionDriver, DistributionPublication,
} from '../types/college-distribution'
import type { TravelDate } from '../types/reservation-availability'
import { getReservationClosingTime, getTransportDate } from '../utils/reservation-availability'
import { useReservationsStore } from './reservations'

interface DistributionRecord {
  draft: ReadonlyMap<string, DistributionDriver> | null
  publications: readonly DistributionPublication[]
  publishedReservations: string | undefined
  history: readonly DistributionChange[]
}

const noPublications: readonly DistributionPublication[] = Object.freeze([])

type CollegeEdit =
  | { type: 'assigned' | 'transferred'; college: string; driver: SessionUser }
  | { type: 'removed'; college: string }

function driverIdentity({ id, name }: SessionUser): DistributionDriver {
  return Object.freeze({ id, name })
}

export const useCollegeDistributionsStore = defineStore('college-distributions', () => {
  const reservations = useReservationsStore()
  const session = useSessionStore()
  const observedDrivers = shallowReactive(new Map<string, SessionUser>())
  const regularRecords = shallowReactive(new Map<TravelDate, DistributionRecord>())
  const demoRecords = shallowReactive(new Map<TravelDate, DistributionRecord>())
  if (import.meta.env.DEV && !import.meta.env.PROD) {
    watch(driverDemoEnabled, active => {
      if (!active) {
        demoRecords.clear()
        for (const id of observedDrivers.keys()) {
          if (isDemoDriver(id)) observedDrivers.delete(id)
        }
      }
    }, { flush: 'sync' })
  }
  const records = computed(() => reservations.demoDriver ? demoRecords : regularRecords)
  // O fluxo local conhece as contas mock e os perfis vistos nesta instância.
  watch(() => session.user && { ...session.user }, user => {
    if (!isSessionUser(user)) return
    if (user.role === 'driver' || observedDrivers.has(user.id) || isDemoDriver(user.id)) {
      observedDrivers.set(user.id, user)
    }
  }, { immediate: true, flush: 'sync' })

  const eligibleRoster = computed(() => {
    const driver = reservations.driver
    if (!driver) return new Map<string, SessionUser>()
    const roster = new Map(listMockDrivers(driver.id).map(candidate => [candidate.id, candidate]))
    for (const [id, candidate] of observedDrivers) {
      if (isDemoDriver(id) === reservations.demoDriver) roster.set(id, candidate)
    }
    roster.set(driver.id, driver)
    for (const [id, candidate] of roster) {
      if (candidate.role !== 'driver' || candidate.passwordChangeRequired) roster.delete(id)
    }
    return roster
  })
  const driver = computed(() => {
    const user = reservations.driver
    return user && eligibleRoster.value.has(user.id) ? user : undefined
  })

  function getSchedule(travelDate: TravelDate, now: Date) {
    if (!/^\d{4,}-\d{2}-\d{2}$/.test(travelDate)) return 'no-date'
    const today = getTransportDate(now)
    if (travelDate < today) return 'past'
    if (travelDate > today) return 'future'
    return now < getReservationClosingTime(travelDate) ? 'before-closing' : 'open'
  }

  function getOrganization(travelDate: TravelDate, now: Date) {
    const schedule = getSchedule(travelDate, now)
    const distribution = getDistribution(travelDate)
    const colleges = distribution?.colleges ?? (driver.value
      ? Array.from(reservations.countConfirmedByCollege(travelDate), ([college, studentCount]) => ({
        college, studentCount, driver: null,
      }))
      : [])
    const canManage = Boolean(driver.value && schedule === 'open')
    const record = driver.value ? records.value.get(travelDate) : undefined
    const publication = record?.publications.at(-1)
    const hasIneligibleAssignments = hasIneligibleDrivers(record?.draft?.values() ?? [])
    return {
      schedule,
      driver: driver.value,
      status: distribution?.status,
      colleges,
      history: distribution?.history,
      canEdit: canManage && distribution?.status !== 'PUBLICADA',
      canPublish: canManage && distribution?.status !== 'PUBLICADA' &&
        !hasUnassignedColleges(travelDate) && !hasIneligibleAssignments,
      canReopen: canManage && distribution?.status === 'PUBLICADA',
      publication,
      eligibleDrivers: driver.value ? Array.from(eligibleRoster.value.values(), user => ({ ...user })) : [],
      hasIneligibleAssignments,
      needsRevalidation: Boolean(publication && (
        record?.publishedReservations !== reservationSnapshot(travelDate) ||
        hasIneligibleDrivers(publication.colleges.flatMap(college => college.driver ? [college.driver] : []))
      )),
    }
  }

  function getPublications(travelDate: TravelDate) {
    return (driver.value && records.value.get(travelDate)?.publications) || noPublications
  }

  function getDistribution(travelDate: TravelDate): CollegeDistribution | undefined {
    if (!driver.value) return
    const record = records.value.get(travelDate)
    if (!record) return
    if (!record.draft) {
      const publication = record.publications.at(-1)!
      return { travelDate, status: 'PUBLICADA', colleges: publication.colleges,
        totalStudents: publication.totalStudents, history: record.history }
    }
    const colleges = getAllocations(travelDate, record.draft)
    return { travelDate, status: 'RASCUNHO', colleges,
      totalStudents: countStudents(colleges), history: record.history }
  }

  function getAllocations(travelDate: TravelDate, assignments: ReadonlyMap<string, DistributionDriver>): CollegeAllocation[] {
    const counts = reservations.countConfirmedByCollege(travelDate)
    return [...new Set([...counts.keys(), ...assignments.keys()])].map(college => ({
      college,
      studentCount: counts.get(college) ?? 0,
      driver: assignments.get(college) ?? null,
    }))
  }

  function countStudents(colleges: readonly CollegeAllocation[]) {
    return colleges.reduce((total, college) => total + college.studentCount, 0)
  }

  function reservationSnapshot(travelDate: TravelDate) {
    const reservationsById = reservations.listDriverReservations(travelDate)
      .sort((left, right) => left.id.localeCompare(right.id))
    return JSON.stringify(reservationsById.map(({ id, college }) => [id, college]))
  }

  function hasIneligibleDrivers(assignments: Iterable<DistributionDriver>) {
    return Array.from(assignments).some(assigned => !eligibleRoster.value.has(assigned.id))
  }

  function authorize(travelDate: TravelDate) {
    const user = driver.value
    if (!user) return 'driver-required'
    const now = new Date()
    if (getSchedule(travelDate, now) !== 'open') return 'outside-window'
    return { author: driverIdentity(user), at: now.toISOString() }
  }

  function hasUnassignedColleges(travelDate: TravelDate) {
    const assignments = records.value.get(travelDate)?.draft
    return Array.from(reservations.countConfirmedByCollege(travelDate).keys())
      .some(college => !assignments?.has(college))
  }

  function newDraft(audit: Pick<DistributionChange, 'author' | 'at'>): DistributionRecord {
    return {
      draft: new Map(),
      publications: noPublications,
      publishedReservations: undefined,
      history: Object.freeze([Object.freeze({ ...audit, type: 'created' as const })]),
    }
  }

  function save(travelDate: TravelDate, record: DistributionRecord, change: DistributionChange) {
    records.value.set(travelDate, {
      ...record,
      history: Object.freeze([...record.history, Object.freeze(change)]),
    })
  }

  function editCollege(travelDate: TravelDate, edit: CollegeEdit, createDraft = false) {
    const audit = authorize(travelDate)
    if (typeof audit === 'string') return audit
    const existing = records.value.get(travelDate)
    const record = existing ?? (createDraft ? newDraft(audit) : undefined)
    if (!record) return 'not-found'
    if (!record.draft) return 'not-draft'

    const { college, type } = edit
    const previousDriver = record.draft.get(college)
    const assignments = new Map(record.draft)
    if (type === 'removed') {
      if (!previousDriver) return 'not-assigned'
      assignments.delete(college)
      save(travelDate, { ...record, draft: assignments }, { ...audit, type, college, previousDriver })
      return type
    }
    if (!isSessionUser(edit.driver) || edit.driver.role !== 'driver' || edit.driver.passwordChangeRequired) {
      return 'invalid-driver'
    }
    const eligibleDriver = eligibleRoster.value.get(edit.driver.id)
    if (!eligibleDriver) return 'invalid-driver'
    if (type === 'assigned') {
      if (previousDriver) return 'already-assigned'
      if (!reservations.countConfirmedByCollege(travelDate).has(college)) return 'college-not-found'
    } else {
      if (!previousDriver) return 'not-assigned'
      if (previousDriver.id === edit.driver.id) return 'same-driver'
    }

    const driver = driverIdentity(eligibleDriver)
    assignments.set(college, driver)
    const change: DistributionChange = previousDriver
      ? { ...audit, type: 'transferred', college, previousDriver, driver }
      : { ...audit, type: 'assigned', college, driver }
    save(travelDate, { ...record, draft: assignments }, change)
    return type
  }

  function assign(travelDate: TravelDate, college: string, driver: SessionUser, createDraft = false) {
    return editCollege(travelDate, { type: 'assigned', college, driver }, createDraft)
  }

  function remove(travelDate: TravelDate, college: string) {
    return editCollege(travelDate, { type: 'removed', college })
  }

  function transfer(travelDate: TravelDate, college: string, driver: SessionUser) {
    return editCollege(travelDate, { type: 'transferred', college, driver })
  }

  function publish(travelDate: TravelDate) {
    const audit = authorize(travelDate)
    if (typeof audit === 'string') return audit
    const record = records.value.get(travelDate) ?? newDraft(audit)
    if (!record.draft) return 'not-draft'
    if (hasUnassignedColleges(travelDate)) return 'unassigned-colleges'
    if (hasIneligibleDrivers(record.draft.values())) return 'invalid-driver'
    const colleges = Object.freeze(getAllocations(travelDate, record.draft).map(college => Object.freeze(college)))
    const publication = Object.freeze({
      ...audit,
      version: record.publications.length + 1,
      colleges,
      totalStudents: countStudents(colleges),
    })
    save(travelDate, {
      ...record,
      draft: null,
      publications: Object.freeze([...record.publications, publication]),
      publishedReservations: reservationSnapshot(travelDate),
    }, { ...audit, type: 'published' })
    return 'published'
  }

  function reopen(travelDate: TravelDate) {
    const audit = authorize(travelDate)
    if (typeof audit === 'string') return audit
    const record = records.value.get(travelDate)
    if (!record) return 'not-found'
    if (record.draft) return 'not-published'
    const draft = new Map<string, DistributionDriver>()
    for (const { college, driver } of record.publications.at(-1)!.colleges) {
      if (driver) draft.set(college, driver)
    }
    save(travelDate, { ...record, draft }, { ...audit, type: 'reopened' })
    return 'reopened'
  }

  return { getDistribution, getOrganization, getPublications, assign, remove, transfer, publish, reopen }
})
