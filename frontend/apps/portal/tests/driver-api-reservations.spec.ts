import { afterEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { ApiSessionError } from '@maragobus/shared/auth/api-session'
import { useSessionStore } from '@maragobus/shared/auth/session'
import { useDriverApiReservations } from '../src/stores/driver-api-reservations'

vi.mock('@maragobus/shared/auth/service', async importOriginal => ({
  ...await importOriginal<typeof import('@maragobus/shared/auth/service')>(),
  mockAuthAvailable: false,
}))
afterEach(() => vi.restoreAllMocks())

const date = '2026-12-04'
const faculty = '16d22352-17d5-4e88-aef0-51f916c01a01'
const point = '16d22352-17d5-4e88-aef0-51f916c01a02'
const passenger = { reservaId: 'reserva-ficticia', alunoId: 'aluno-ficticio', alunoNome: 'Aluno da API',
  dataUtilizacao: date, faculdadeId: faculty, faculdadeNome: 'Faculdade da API',
  pontoEmbarqueId: point, pontoEmbarqueNome: 'Ponto da API' }
const summary = { dataUtilizacao: date, totalReservas: 11, quantidadeFaculdades: 1,
  faculdades: [{ faculdadeId: faculty, faculdadeNome: 'Faculdade da API', totalReservas: 11,
    pontosEmbarque: [{ pontoEmbarqueId: point, pontoEmbarqueNome: 'Ponto da API', totalReservas: 11 }] }] }
const emptySummary = { ...summary, totalReservas: 0, quantidadeFaculdades: 0, faculdades: [] }
const page = (content: unknown[], number = 0, totalPages = 0) => ({ content, page: { number, totalPages } })

function setup() {
  const pinia = createPinia()
  setActivePinia(pinia)
  const session = useSessionStore()
  session.user = { id: 'motorista-ficticio', name: 'Motorista da API', role: 'driver' }
  const request = vi.spyOn(session, 'request')
  return { pinia, session, request, store: useDriverApiReservations() }
}

it('carrega totais e agrupamentos da API e solicita a página com os filtros UUID', async () => {
  const { store, request } = setup()
  request.mockResolvedValueOnce(Response.json(summary))
    .mockResolvedValueOnce(Response.json(page([passenger], 0, 2)))
    .mockResolvedValueOnce(Response.json(page([passenger], 1, 2)))
  await store.load(date)
  expect(store.summary).toEqual(summary)
  expect(store.passengers).toEqual([passenger])
  expect(request.mock.calls[0]?.[0]).toBe('/api/motorista/reservas/resumo?data=2026-12-04')
  await store.loadPassengers(date, { facultyId: faculty, pointId: point, page: 1 })
  const url = new URL(String(request.mock.calls[2]?.[0]), 'http://localhost')
  expect(url.pathname).toBe('/api/motorista/reservas/passageiros')
  expect(Object.fromEntries(url.searchParams)).toEqual({
    data: date, page: '1', size: '10', faculdadeId: faculty, pontoEmbarqueId: point,
  })
  expect(store.page).toEqual({ number: 1, totalPages: 2 })
})

it('substitui a lista na nova consulta e não conserva a reserva que foi cancelada no servidor', async () => {
  const { store, request } = setup()
  request.mockResolvedValueOnce(Response.json(summary)).mockResolvedValueOnce(Response.json(page([passenger])))
    .mockResolvedValueOnce(Response.json(emptySummary)).mockResolvedValueOnce(Response.json(page([])))
  await store.load(date)
  expect(store.passengers[0]?.alunoNome).toBe(passenger.alunoNome)
  await store.load(date)
  expect(store.summary?.totalReservas).toBe(0)
  expect(store.passengers).toEqual([])
})

it.each([[401, 'Sessão'], [403, 'permissão'], [0, 'conexão']])('trata erro %s sem dados simulados', async (status, message) => {
  const { store, request } = setup()
  if (status === 0) request.mockRejectedValueOnce(new ApiSessionError(0, 'Falha de conexão com a API.'))
  else request.mockResolvedValueOnce(new Response(null, { status }))
  await store.loadPassengers(date)
  expect(store.errors.passengers).toContain(message)
  expect(store.passengers).toEqual([])
})

it('apaga dados da sessão anterior e não consulta como aluno', async () => {
  const { store, session, request } = setup()
  request.mockResolvedValueOnce(Response.json(summary)).mockResolvedValueOnce(Response.json(page([passenger])))
  await store.load(date)
  session.user = { id: 'aluno', name: 'Aluno da API', role: 'student' }
  await store.load(date)
  expect(store.summary).toBeNull()
  expect(store.passengers).toEqual([])
  expect(request).toHaveBeenCalledTimes(2)
})

it('renderiza totais do resumo, filtros e passageiros, e remove a linha após atualizar', async () => {
  const { pinia, request } = setup()
  const { flushPromises, mount } = await import('@vue/test-utils')
  const { default: Page } = await import('../src/pages/DriverApiReservationsPage.vue')
  request.mockResolvedValueOnce(Response.json(summary)).mockResolvedValueOnce(Response.json(page([passenger], 0, 2)))
    .mockResolvedValueOnce(Response.json(page([passenger])))
    .mockResolvedValueOnce(Response.json(page([passenger])))
    .mockResolvedValueOnce(Response.json(emptySummary)).mockResolvedValueOnce(Response.json(page([])))
  const wrapper = mount(Page, { global: { plugins: [pinia] } })
  await flushPromises()
  expect(wrapper.text()).toContain('11 reservas confirmadas')
  expect(wrapper.text()).toContain(passenger.alunoNome)
  expect(wrapper.text()).toContain('Página 1 de 2')
  await wrapper.get('#driver-faculty-filter').setValue(faculty)
  await flushPromises()
  await wrapper.get('#driver-boarding-point-filter').setValue(point)
  await flushPromises()
  expect(String(request.mock.calls[3]?.[0])).toContain('faculdadeId=' + faculty + '&pontoEmbarqueId=' + point)
  const refresh = wrapper.findAll('button').find(button => button.text() === 'Atualizar consultas')
  expect(refresh).toBeDefined()
  await refresh!.trigger('click')
  await flushPromises()
  expect(wrapper.text()).toContain('Nenhum passageiro confirmado')
  expect(wrapper.text()).not.toContain(passenger.alunoNome)
  expect(wrapper.text()).not.toMatch(/demonstrativo|advertência|telefone/i)
})
