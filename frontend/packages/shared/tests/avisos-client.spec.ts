import { describe, expect, it, vi } from 'vitest'
import { AvisosApiError, createAvisosClient } from '../src/api/avisos'

describe('createAvisosClient', () => {
  it('publica aviso administrativo via POST /api/avisos', async () => {
    const mockFetch = vi.fn().mockResolvedValue({
      ok: true,
      json: async () => ({ id: 'aviso-1', titulo: 'Aviso Geral', escopo: 'GERAL', arquivado: false }),
    })

    const client = createAvisosClient({ baseUrl: 'http://localhost:8080/', fetchFn: mockFetch as unknown as typeof fetch })
    const result = await client.publicar({
      titulo: 'Aviso Geral',
      conteudo: 'Conteudo valido',
      escopo: 'GERAL',
      faculdadeDestinoId: null,
    })

    expect(mockFetch).toHaveBeenCalledWith(
      'http://localhost:8080/api/avisos',
      expect.objectContaining({
        method: 'POST',
        credentials: 'include',
      }),
    )
    expect(result.id).toBe('aviso-1')
  })

  it('lista avisos para administracao com query params', async () => {
    const mockFetch = vi.fn().mockResolvedValue({
      ok: true,
      json: async () => ({ content: [] }),
    })

    const client = createAvisosClient({ baseUrl: 'http://localhost:8080', fetchFn: mockFetch as unknown as typeof fetch })
    await client.listarParaAdministracao({ incluirArquivados: true, page: 1, size: 20 })

    expect(mockFetch).toHaveBeenCalledWith(
      'http://localhost:8080/api/avisos?incluirArquivados=true&page=1&size=20',
      expect.objectContaining({ method: 'GET' }),
    )
  })

  it('arquiva aviso via POST /api/avisos/{id}/arquivar', async () => {
    const mockFetch = vi.fn().mockResolvedValue({
      ok: true,
      json: async () => ({ id: 'aviso-1', arquivado: true }),
    })

    const client = createAvisosClient({ baseUrl: 'http://localhost:8080', fetchFn: mockFetch as unknown as typeof fetch })
    const result = await client.arquivar('aviso-1')

    expect(mockFetch).toHaveBeenCalledWith(
      'http://localhost:8080/api/avisos/aviso-1/arquivar',
      expect.objectContaining({ method: 'POST' }),
    )
    expect(result.arquivado).toBe(true)
  })

  it('lista avisos para aluno e marca leitura', async () => {
    const mockFetch = vi
      .fn()
      .mockResolvedValueOnce({ ok: true, json: async () => ({ content: [{ id: 'a-1', lido: false }] }) })
      .mockResolvedValueOnce({ ok: true, json: async () => ({ id: 'a-1', lido: true }) })

    const client = createAvisosClient({ baseUrl: 'http://localhost:8080', fetchFn: mockFetch as unknown as typeof fetch })
    const page = await client.listarParaAluno({ page: 0, size: 10 })
    const read = await client.marcarComoLido('a-1')

    expect(page.content).toHaveLength(1)
    expect(read.lido).toBe(true)
    expect(mockFetch).toHaveBeenNthCalledWith(
      1,
      'http://localhost:8080/api/avisos/aluno?page=0&size=10',
      expect.objectContaining({ method: 'GET' }),
    )
    expect(mockFetch).toHaveBeenNthCalledWith(
      2,
      'http://localhost:8080/api/avisos/a-1/leitura',
      expect.objectContaining({ method: 'POST' }),
    )
  })

  it('lanca AvisosApiError com detail do ProblemDetail em falha HTTP', async () => {
    const mockFetch = vi.fn().mockResolvedValue({
      ok: false,
      status: 409,
      json: async () => ({ title: 'Conflict', status: 409, detail: 'O aviso já está arquivado.' }),
    })

    const client = createAvisosClient({ baseUrl: 'http://localhost:8080', fetchFn: mockFetch as unknown as typeof fetch })
    await expect(client.arquivar('aviso-1')).rejects.toMatchObject<Partial<AvisosApiError>>({
      name: 'AvisosApiError',
      status: 409,
      message: 'O aviso já está arquivado.',
      detail: 'O aviso já está arquivado.',
    })
  })
})
