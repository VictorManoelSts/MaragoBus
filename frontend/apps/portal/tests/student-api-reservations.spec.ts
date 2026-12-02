import { afterEach, expect, it, vi } from 'vitest'
import { createPinia, setActivePinia } from 'pinia'
import { ApiSessionError } from '@maragobus/shared/auth/api-session'

vi.mock('@maragobus/shared/auth/service', async importOriginal => ({
  ...await importOriginal<typeof import('@maragobus/shared/auth/service')>(),
  mockAuthAvailable: false,
}))

afterEach(() => vi.restoreAllMocks())

const profile = { id: 'aluno', nome: 'Aluno de teste', perfilAluno: {
  faculdadeNome: 'Faculdade de teste', cursoNome: 'Curso de teste',
  pontoEmbarquePadraoId: '67439593-5819-425b-bcd1-5ddd986011b7', pontoEmbarquePadraoNome: 'Ponto de teste',
} }
const reservation = {
  id: 'reserva-1', dataUtilizacao: '2026-12-04', statusReserva: 'CONFIRMADA',
  pontoEmbarqueId: profile.perfilAluno.pontoEmbarquePadraoId,
  faculdadeNome: 'Faculdade de teste', pontoEmbarqueNome: 'Ponto de teste',
}
const panel = (current: unknown = null) => Response.json({ reservaAtual: current, proximaReserva: null })
const history = (content: unknown[]) => Response.json({ content, page: { number: 0, totalPages: 1 } })

async function setup() {
  const pinia = createPinia()
  setActivePinia(pinia)
  const { useSessionStore } = await import('@maragobus/shared/auth/session')
  const { useStudentApiReservations } = await import('../src/stores/student-api-reservations')
  const session = useSessionStore()
  session.user = { id: profile.id, name: profile.nome, role: 'student' }
  const request = vi.spyOn(session, 'request')
  return { store: useStudentApiReservations(), session, request, pinia }
}

it('carrega perfil e dados reais do painel e do histórico sem inserir reservas locais', async () => {
  const { store, request, session } = await setup()
  request.mockResolvedValueOnce(Response.json(profile)).mockResolvedValueOnce(panel()).mockResolvedValueOnce(history([]))
  await store.load('home')
  await store.load('history')
  expect(store.profile?.perfilAluno?.pontoEmbarquePadraoId).toBe(profile.perfilAluno.pontoEmbarquePadraoId)
  expect(store.panel?.reservaAtual).toBeNull()
  expect(store.history).toEqual([])
  expect(request.mock.calls.map(([path]) => path)).toEqual([
    '/api/alunos/me/perfil', '/api/reservas/atual', '/api/reservas/historico?page=0&size=10',
  ])
  session.user = null
  expect(store.profile).toBeNull()
  expect(store.panel).toBeNull()
  expect(store.history).toEqual([])
})

it('cria com o UUID padrão, consulta novamente a API e atualiza o comprovante após cancelar', async () => {
  const { store, request } = await setup()
  const cancelled = { ...reservation, statusReserva: 'CANCELADA_PELO_ALUNO' }
  request.mockResolvedValueOnce(Response.json(profile)).mockResolvedValueOnce(panel())
    .mockResolvedValueOnce(Response.json(reservation)).mockResolvedValueOnce(panel(reservation)).mockResolvedValueOnce(history([reservation]))
    .mockResolvedValueOnce(Response.json(cancelled)).mockResolvedValueOnce(panel()).mockResolvedValueOnce(history([cancelled]))
  await store.load('home')
  expect(await store.create()).toBe(true)
  expect(JSON.parse(String(request.mock.calls[2]?.[1]?.body))).toEqual({ pontoEmbarqueId: profile.perfilAluno.pontoEmbarquePadraoId })
  expect(store.panel?.reservaAtual?.id).toBe(reservation.id)
  expect(store.history[0]?.statusReserva).toBe('CONFIRMADA')
  expect(await store.cancel(reservation.id)).toBe(true)
  expect(request.mock.calls[5]?.[0]).toBe('/api/reservas/reserva-1/cancelamento')
  expect(store.panel?.reservaAtual).toBeNull()
  expect(store.history[0]?.statusReserva).toBe('CANCELADA_PELO_ALUNO')
})

it('mostra o conflito de janela informado pelo servidor sem criar reserva local', async () => {
  const { store, request } = await setup()
  request.mockResolvedValueOnce(Response.json(profile)).mockResolvedValueOnce(panel())
    .mockResolvedValueOnce(Response.json({
      codigo: 'CONFLITO_NEGOCIO', mensagem: 'Nenhuma janela de reservas está aberta no momento.',
    }, { status: 409 }))
  await store.load('home')
  expect(await store.create()).toBe(false)
  expect(store.actionError).toContain('Nenhuma janela')
  expect(store.panel?.reservaAtual).toBeNull()
  expect(store.history).toEqual([])
})

it('preserva o conflito de ponto do servidor e os snapshots do histórico sem reenviar a operação', async () => {
  const { store, request } = await setup()
  const cancelled = { ...reservation, id: 'reserva-anterior', statusReserva: 'CANCELADA_PELO_ALUNO', pontoEmbarqueNome: 'Ponto anterior' }
  const detail = 'Já existe reserva confirmada com outro ponto. Use a alteração de ponto.'
  request.mockResolvedValueOnce(Response.json(profile)).mockResolvedValueOnce(panel(reservation))
    .mockResolvedValueOnce(history([cancelled, reservation]))
    .mockResolvedValueOnce(Response.json({ detail }, { status: 409 }))
  await store.load('home')
  await store.load('history')
  expect(await store.create()).toBe(false)
  expect(store.actionError).toBe(detail)
  expect(store.panel?.reservaAtual).toEqual(reservation)
  expect(store.history).toEqual([cancelled, reservation])
  expect(request).toHaveBeenCalledTimes(4)
})

it('orienta a alteração quando a API devolve uma reserva existente com outro ponto', async () => {
  const { store, request } = await setup()
  const existing = { ...reservation, pontoEmbarqueId: 'outro-ponto', pontoEmbarqueNome: 'Ponto anterior' }
  request.mockResolvedValueOnce(Response.json(profile)).mockResolvedValueOnce(panel(existing))
    .mockResolvedValueOnce(Response.json(existing)).mockResolvedValueOnce(panel(existing))
    .mockResolvedValueOnce(history([existing]))
  await store.load('home')
  expect(await store.create()).toBe(false)
  expect(store.actionError).toContain('alteração de ponto')
  expect(store.panel?.reservaAtual).toEqual(existing)
  expect(store.history).toEqual([existing])
  expect(request.mock.calls.filter(([, init]) => init?.method === 'POST')).toHaveLength(1)
})

it.each([[401, 'Sessão'], [403, 'permissão'], [0, 'conexão']])('apresenta erro %s', async (status, message) => {
  const { store, request } = await setup()
  if (status === 0) request.mockRejectedValueOnce(new ApiSessionError(0, 'Falha de conexão com a API.'))
  else request.mockResolvedValueOnce(new Response(null, { status }))
  await store.load('history')
  expect(store.errors.history).toContain(message)
  expect(store.history).toEqual([])
})

it.each([
  ['CONFIRMADA', 'Confirmada'],
  ['CANCELADA_PELO_ALUNO', 'Cancelada'],
  ['ESTADO_FUTURO', 'Situação indisponível'],
  [null, 'Nenhuma reserva atual informada pelo servidor.'],
])('apresenta no painel real o estado recebido %s', async (statusReserva, message) => {
  const { request, pinia } = await setup()
  const { flushPromises, mount } = await import('@vue/test-utils')
  const { createRouter, createMemoryHistory } = await import('vue-router')
  const { default: Page } = await import('../src/pages/StudentApiReservationsPage.vue')
  const router = createRouter({ history: createMemoryHistory(), routes: [
    { path: '/', component: Page, name: 'reservations' },
    { path: '/comprovante', component: Page, name: 'receipt' },
  ] })
  await router.push('/')
  request.mockResolvedValueOnce(Response.json(profile))
    .mockResolvedValueOnce(panel(statusReserva ? { ...reservation, statusReserva } : null))
  const wrapper = mount(Page, { props: { view: 'home' }, global: { plugins: [pinia, router] } })
  await flushPromises()
  expect(wrapper.text()).toContain(message)
  expect(wrapper.find('[href="/comprovante"]').exists()).toBe(statusReserva === 'CONFIRMADA')
  expect(request).toHaveBeenCalledTimes(2)
  wrapper.unmount()
})

it('renderiza somente os dados reais do comprovante e os remove quando o painel fica vazio', async () => {
  const { request, pinia } = await setup()
  const { flushPromises, mount } = await import('@vue/test-utils')
  const { createRouter, createMemoryHistory } = await import('vue-router')
  const { default: Page } = await import('../src/pages/StudentApiReservationsPage.vue')
  const router = createRouter({ history: createMemoryHistory(), routes: [
    { path: '/', component: Page, name: 'receipt' },
  ] })
  await router.push('/')
  request.mockResolvedValueOnce(panel(reservation)).mockResolvedValueOnce(history([])).mockResolvedValueOnce(panel())
  const wrapper = mount(Page, { props: { view: 'receipt' }, global: { plugins: [pinia, router] } })
  await flushPromises()
  expect(wrapper.text()).toContain(reservation.pontoEmbarqueNome)
  expect(wrapper.text()).not.toMatch(/ônibus|motorista|demonstrativo/i)
  await wrapper.setProps({ view: 'history' })
  await flushPromises()
  await wrapper.setProps({ view: 'receipt' })
  await flushPromises()
  expect(wrapper.text()).toContain('Não há reserva atual')
  expect(wrapper.text()).not.toContain(reservation.pontoEmbarqueNome)
})
