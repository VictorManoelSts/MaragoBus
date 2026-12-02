import type {
  ReservationAvailability, ReservationWindow, TransportClosure, TravelDate,
} from '../types/reservation-availability'

export const transportTimeZone = 'America/Maceio'

const transportClock = new Intl.DateTimeFormat('en-GB', {
  timeZone: transportTimeZone,
  year: 'numeric', month: '2-digit', day: '2-digit',
  hour: '2-digit', minute: '2-digit', second: '2-digit', hourCycle: 'h23',
})

function transportWallTime(instant: Date) {
  const parts = Object.fromEntries(transportClock.formatToParts(instant).map(({ type, value }) => [type, value]))
  return `${parts.year.padStart(4, '0')}-${parts.month}-${parts.day}T${parts.hour}:${parts.minute}:${parts.second}Z`
}

export function getTransportDate(instant: Date): TravelDate {
  return transportWallTime(instant).slice(0, 10)
}

function transportInstant(date: TravelDate, hour: '11' | '16' | '17'): Date {
  // Interpret the civil time as UTC only to compute the zone offset at that date.
  const wallTime = Date.parse(`${date}T${hour}:00:00Z`)
  const offset = Date.parse(transportWallTime(new Date(wallTime))) - wallTime
  return new Date(wallTime - offset)
}

export function getCancellationDeadline(date: TravelDate): Date {
  return transportInstant(date, '16')
}

export function getReservationClosingTime(date: TravelDate): Date {
  return transportInstant(date, '11')
}

function civilDate(date: TravelDate): Date {
  return new Date(`${date}T00:00:00Z`)
}

export function isRegularTravelDay(date: TravelDate): boolean {
  const weekday = civilDate(date).getUTCDay()
  return weekday >= 1 && weekday <= 5
}

function adjacentEffectiveTravelDay(
  date: TravelDate, direction: 1 | -1, closures: readonly TransportClosure[],
): TravelDate {
  const cursor = civilDate(date)
  do {
    cursor.setUTCDate(cursor.getUTCDate() + direction)
    date = cursor.toISOString().slice(0, 10)
  } while (!isRegularTravelDay(date) || findTransportClosure(date, closures))
  return date
}

export function nextRegularTravelDay(date: TravelDate): TravelDate {
  return adjacentEffectiveTravelDay(date, 1, [])
}

export function findTransportClosure(date: TravelDate, closures: readonly TransportClosure[]) {
  return closures.find(closure => closure.date === date)
}

export function getReservationWindow(
  travelDate: TravelDate, closures: readonly TransportClosure[] = [],
): ReservationWindow {
  if (!isRegularTravelDay(travelDate) || findTransportClosure(travelDate, closures)) {
    throw new RangeError('A viagem deve ocorrer em um dia com transporte.')
  }
  return {
    travelDate,
    opensAt: transportInstant(adjacentEffectiveTravelDay(travelDate, -1, closures), '17'),
    closesAt: getReservationClosingTime(travelDate),
  }
}

export function isReservationWindowOpen(window: ReservationWindow, reference: Date): boolean {
  return reference >= window.opensAt && reference < window.closesAt
}

export function getNextReservationOpening(
  reference: Date, closures: readonly TransportClosure[] = [],
): ReservationWindow {
  const today = getTransportDate(reference)
  let date = adjacentEffectiveTravelDay(today, 1, closures)
  while (true) {
    const window = getReservationWindow(date, closures)
    if (window.opensAt > reference) return window
    date = adjacentEffectiveTravelDay(date, 1, closures)
  }
}

export function getReservationAvailability(
  reference: Date, closures: readonly TransportClosure[] = [],
): ReservationAvailability {
  const today = getTransportDate(reference)
  const candidate = isRegularTravelDay(today) && !findTransportClosure(today, closures)
    && reference < getReservationClosingTime(today)
    ? today : adjacentEffectiveTravelDay(today, 1, closures)
  const window = getReservationWindow(candidate, closures)
  if (isReservationWindowOpen(window, reference)) {
    return { status: 'open', window }
  }

  return { status: 'waiting', nextWindow: getNextReservationOpening(reference, closures) }
}
