import { beforeEach, describe, expect, it, vi } from 'vitest'
import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { createAvisosClient, type AvisosClient, type AvisoAdministrativoResponse, type AvisoAlunoResponse } from '@maragobus/shared'
import AnnouncementsPage from '../src/pages/AnnouncementsPage.vue'
import { avisosServiceKey } from '../src/stores/announcements'

function makeAviso(overrides: Partial<AvisoAdministrativoResponse> = {}): AvisoAdministrativoResponse {
  return {
    id: 'aviso-1',
    titulo: 'Ajuste de horÃ¡rio na rota central',
    conteudo: 'Os Ã´nibus partirÃ£o 10 minutos mais cedo no turno da noite.',
    escopo: 'GERAL',
    faculdadeDestinoId: null,
    faculdadeDestinoNome: null,
    administradorResponsavelId: 'admin-1',
    administradorResponsavelNome: 'Coordenação MaragoBus',
    dataHoraPublicacao: '2026-11-28T18:00:00-03:00',
    arquivado: false,
    dataHoraArquivamento: null,
    arquivadoPorId: null,
    arquivadoPorNome: null,
    ...overrides,
  }
}

function makeAvisoAluno(id: string): AvisoAlunoResponse {
  return {
    id,
    titulo: 'Aviso do aluno',
    conteudo: 'ConteÃºdo do aviso para o aluno.',
    escopo: 'GERAL',
    faculdadeDestinoId: null,
    faculdadeDestinoNome: null,
    dataHoraPublicacao: '2026-11-28T18:00:00-03:00',
    lido: true,
    dataHoraLeitura: '2026-11-28T19:10:00-03:00',
  }
}

function createMockClient(overrides: Partial<AvisosClient> = {}): AvisosClient {
  return {
    publicar: vi.fn(async (payload) => makeAviso({
      id: 'aviso-novo',
      titulo: payload.titulo,
      conteudo: payload.conteudo,
      escopo: payload.escopo,
      faculdadeDestinoId: payload.faculdadeDestinoId ?? null,
      faculdadeDestinoNome: payload.escopo === 'POR_FACULDADE' ? 'Faculdade Central' : null,
    })),
    listarParaAdministracao: vi.fn(async () => ({
      content: [makeAviso()],
      page: { number: 0, size: 50, totalElements: 1, totalPages: 1 },
    })),
    arquivar: vi.fn(async (id) => makeAviso({
      id,
      arquivado: true,
      dataHoraArquivamento: '2026-11-28T19:00:00-03:00',
      arquivadoPorId: 'admin-1',
      arquivadoPorNome: 'Coordenação MaragoBus',
    })),
    listarParaAluno: vi.fn(async () => ({
      content: [],
      page: { number: 0, size: 50, totalElements: 0, totalPages: 0 },
    })),
    marcarComoLido: vi.fn(async (id) => makeAvisoAluno(id)),
    ...overrides,
  }
}

function mountPage(client: AvisosClient) {
  const pinia = createPinia()
  setActivePinia(pinia)
  return mount(AnnouncementsPage, {
    global: {
      plugins: [pinia],
      provide: { [avisosServiceKey as symbol]: client },
      stubs: { teleport: true },
    },
  })
}

describe('Avisos administrativos no Admin', () => {
  beforeEach(() => { vi.clearAllMocks() })

  it('lista avisos carregados ao montar a pÃ¡gina', async () => {
    const client = createMockClient()
    const wrapper = mountPage(client)
    await flushPromises()
    expect(client.listarParaAdministracao).toHaveBeenCalledWith({ incluirArquivados: false, page: 0, size: 50 })
    expect(wrapper.text()).toContain('Ajuste de horÃ¡rio na rota central')
    expect(wrapper.text()).toContain('Coordenação MaragoBus')
  })

  it('publica um novo aviso por faculdade pelo modal', async () => {
    const client = createMockClient()
    const wrapper = mountPage(client)
    await flushPromises()
    const newButton = wrapper.findAll('button').find((btn) => btn.text().includes('Novo aviso'))
    expect(newButton).toBeDefined()
    await newButton!.trigger('click')
    await flushPromises()
    const inputsBefore = wrapper.findAll('input').filter((i) => i.attributes('type') !== 'search' && i.attributes('type') !== 'checkbox')
    await inputsBefore[0].setValue('Aviso exclusivo da faculdade')
    await wrapper.find('textarea').setValue('Ponto de embarque alterado temporariamente.')
    await wrapper.find('select').setValue('POR_FACULDADE')
    await flushPromises()
    const inputsAfter = wrapper.findAll('input').filter((i) => i.attributes('type') !== 'search' && i.attributes('type') !== 'checkbox')
    await inputsAfter[inputsAfter.length - 1].setValue('fac-123')
    await wrapper.find('form').trigger('submit.prevent')
    await flushPromises()
    expect(client.publicar).toHaveBeenCalledWith({
      titulo: 'Aviso exclusivo da faculdade',
      conteudo: 'Ponto de embarque alterado temporariamente.',
      escopo: 'POR_FACULDADE',
      faculdadeDestinoId: 'fac-123',
    })
    expect(wrapper.text()).toContain('Aviso publicado com sucesso.')
    expect(wrapper.text()).toContain('Aviso exclusivo da faculdade')
  })

  it('recarrega a listagem ao alternar Incluir arquivados', async () => {
    const client = createMockClient()
    const wrapper = mountPage(client)
    await flushPromises()
    const checkbox = wrapper.find('input[type=checkbox]')
    await checkbox.setValue(true)
    await checkbox.trigger('change')
    await flushPromises()
    expect(client.listarParaAdministracao).toHaveBeenLastCalledWith({ incluirArquivados: true, page: 0, size: 50 })
  })

  it('arquiva um aviso existente apÃ³s confirmaÃ§Ã£o no modal', async () => {
    const client = createMockClient()
    const wrapper = mountPage(client)
    await flushPromises()
    await wrapper.findAll('button').find(b => b.attributes('aria-label')?.startsWith('Arquivar '))!.trigger('click')
    await flushPromises()
    await wrapper.find('form').trigger('submit.prevent')
    await flushPromises()
    expect(client.arquivar).toHaveBeenCalledWith('aviso-1')
    expect(wrapper.text()).toContain('Aviso arquivado com sucesso.')
    expect(wrapper.text()).not.toContain('Ajuste de horÃ¡rio na rota central')
  })

  it('exibe mensagem segura quando o carregamento falha', async () => {
    const detail = 'SQLException: falha ao consultar o banco de avisos.'
    const client = createAvisosClient({
      fetchFn: vi.fn(async () => Response.json({ detail }, { status: 503 })),
    })
    const wrapper = mountPage(client)
    await flushPromises()
    expect(wrapper.text()).toContain('O serviço está indisponível.')
    expect(wrapper.text()).not.toContain(detail)
  })
})
