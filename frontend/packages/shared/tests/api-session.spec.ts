import { describe, expect, it, vi } from 'vitest'
import { createApiSession } from '../src/auth/api-session'

const pair = (suffix: string) => ({
  accessToken: 'access-' + suffix,
  refreshToken: 'refresh-' + suffix,
  tokenType: 'Bearer',
  expiresIn: 900,
})
const json = (value: unknown, status = 200) => Response.json(value, { status })
const empty = (status: number) => new Response(null, { status })

describe('sessão da API', () => {
  it('usa o contrato do login, envia Bearer e revoga a sessão no logout', async () => {
    const fetcher = vi.fn<typeof fetch>()
      .mockResolvedValueOnce(json(pair('one')))
      .mockResolvedValueOnce(json({}))
      .mockResolvedValueOnce(empty(204))
    const session = createApiSession('http://localhost:8080/api/', fetcher)
    await session.login({ cpf: '00000000000', password: 'test-only' })
    await session.request('/api/alunos/me/perfil')
    await session.logout()
    expect(fetcher.mock.calls[0][0]).toBe('http://localhost:8080/api/auth/login')
    expect(JSON.parse(String(fetcher.mock.calls[0][1]?.body))).toEqual({ cpf: '00000000000', senha: 'test-only' })
    expect(new Headers(fetcher.mock.calls[1][1]?.headers).get('Authorization')).toBe('Bearer access-one')
    expect(fetcher.mock.calls[2][0]).toBe('http://localhost:8080/api/auth/logout')
    await expect(session.request('/api/alunos/me/perfil')).rejects.toMatchObject({ status: 401 })
  })

  it('renova uma vez para requisições concorrentes e guarda o refresh rotacionado', async () => {
    let refreshes = 0
    const fetcher = vi.fn<typeof fetch>(async (url, init) => {
      if (String(url).endsWith('/auth/login')) return json(pair('one'))
      if (String(url).endsWith('/auth/refresh')) {
        refreshes++
        expect(JSON.parse(String(init?.body))).toEqual({ refreshToken: 'refresh-one' })
        return json(pair('two'))
      }
      return new Headers(init?.headers).get('Authorization') === 'Bearer access-two' ? json({}) : empty(401)
    })
    const session = createApiSession('http://localhost:8080', fetcher)
    await session.login({ cpf: '00000000000', password: 'test-only' })
    const replies = await Promise.all([session.request('/api/test'), session.request('/api/test')])
    expect(replies.map(reply => reply.status)).toEqual([200, 200])
    expect(refreshes).toBe(1)
  })

  it('preserva as credenciais após indisponibilidade na renovação e invalida após rejeição definitiva', async () => {
    const fetcher = vi.fn<typeof fetch>()
      .mockResolvedValueOnce(json(pair('one')))
      .mockResolvedValueOnce(empty(401))
      .mockResolvedValueOnce(empty(503))
      .mockResolvedValueOnce(empty(401))
      .mockResolvedValueOnce(json(pair('two')))
      .mockResolvedValueOnce(empty(200))
      .mockResolvedValueOnce(empty(401))
      .mockResolvedValueOnce(json(pair('three')))
      .mockResolvedValueOnce(empty(401))
    const session = createApiSession('http://localhost:8080', fetcher)
    await session.login({ cpf: '00000000000', password: 'test-only' })
    await expect(session.request('/api/auth/session')).rejects.toMatchObject({ status: 503 })
    expect(session.hasSession()).toBe(true)
    expect((await session.request('/api/auth/session')).status).toBe(200)
    await expect(session.request('/api/auth/session')).rejects.toMatchObject({ status: 401 })
    expect(session.hasSession()).toBe(false)
  })

  it('remove o acesso local antes de concluir a revogação remota', async () => {
    let finish!: (response: Response) => void
    const fetcher = vi.fn<typeof fetch>()
      .mockResolvedValueOnce(json(pair('one')))
      .mockImplementationOnce(() => new Promise(resolve => { finish = resolve }))
    const session = createApiSession('http://localhost:8080', fetcher)
    await session.login({ cpf: '00000000000', password: 'test-only' })
    const logout = session.logout()
    expect(session.hasSession()).toBe(false)
    await expect(session.request('/api/auth/session')).rejects.toMatchObject({ status: 401 })
    finish(empty(503))
    await expect(logout).rejects.toMatchObject({ status: 503 })
    expect(fetcher).toHaveBeenCalledTimes(2)
  })

  it('revoga com o token renovado sem reabrir a sessão ou repetir a operação anterior', async () => {
    let finishRefresh!: (response: Response) => void
    const fetcher = vi.fn<typeof fetch>()
      .mockResolvedValueOnce(json(pair('one')))
      .mockResolvedValueOnce(empty(401))
      .mockImplementationOnce(() => new Promise(resolve => { finishRefresh = resolve }))
      .mockResolvedValueOnce(empty(401))
      .mockResolvedValueOnce(empty(204))
    const session = createApiSession('http://localhost:8080', fetcher)
    await session.login({ cpf: '00000000000', password: 'test-only' })
    const interrupted = expect(session.request('/api/test')).rejects.toMatchObject({ status: 401 })
    await vi.waitFor(() => expect(fetcher).toHaveBeenCalledTimes(3))
    const logout = session.logout()
    expect(session.hasSession()).toBe(false)
    finishRefresh(json(pair('two')))
    await expect(logout).resolves.toBeUndefined()
    await interrupted
    expect(fetcher).toHaveBeenCalledTimes(5)
    expect(String(fetcher.mock.calls[4][0])).toMatch(/\/api\/auth\/logout$/)
    expect(new Headers(fetcher.mock.calls[4][1]?.headers).get('Authorization')).toBe('Bearer access-two')
    expect(session.hasSession()).toBe(false)
  })

  it('preserva 403 sem renovar e limpa a sessão após troca de senha', async () => {
    const fetcher = vi.fn<typeof fetch>()
      .mockResolvedValueOnce(json(pair('one')))
      .mockResolvedValueOnce(empty(403))
      .mockResolvedValueOnce(empty(204))
    const session = createApiSession('http://localhost:8080', fetcher)
    await session.login({ cpf: '00000000000', password: 'test-only' })
    expect((await session.request('/api/usuarios')).status).toBe(403)
    await session.changeRequiredPassword('initial-test', 'new-test')
    expect(JSON.parse(String(fetcher.mock.calls[2][1]?.body))).toEqual({ senhaAtual: 'initial-test', novaSenha: 'new-test' })
    await expect(session.request('/api/usuarios')).rejects.toMatchObject({ status: 401 })
    expect(fetcher).toHaveBeenCalledTimes(3)
  })

  it('distingue credenciais inválidas, indisponibilidade e destino externo', async () => {
    const fetcher = vi.fn<typeof fetch>()
      .mockResolvedValueOnce(json({ codigo: 'NAO_AUTENTICADO', correlationId: 'login-id' }, 401))
      .mockRejectedValueOnce(new TypeError())
    const session = createApiSession('http://localhost:8080', fetcher)
    const credentials = { cpf: '00000000000', password: 'test-only' }
    await expect(session.login(credentials)).rejects.toMatchObject({
      status: 401, code: 'NAO_AUTENTICADO', correlationId: 'login-id', message: 'CPF ou senha incorretos.',
    })
    await expect(session.login(credentials)).rejects.toMatchObject({
      status: 0, message: 'Não foi possível estabelecer conexão com a API. Tente novamente.',
    })
    await expect(session.request('/api/../../outside')).rejects.toThrow()
    expect(fetcher).toHaveBeenCalledTimes(2)
  })

  it('orienta a espera quando o login é limitado e não reenvia a requisição', async () => {
    const fetcher = vi.fn<typeof fetch>().mockResolvedValueOnce(new Response(null, {
      status: 429, headers: { 'Retry-After': '45' },
    }))
    const session = createApiSession('http://localhost:8080', fetcher)

    await expect(session.login({ cpf: '00000000000', password: 'test-only' })).rejects.toMatchObject({
      status: 429, retryAfterSeconds: 45, message: 'Muitas solicitações. Tente novamente em 45 segundos.',
    })
    expect(session.hasSession()).toBe(false)
    expect(fetcher).toHaveBeenCalledTimes(1)
  })
})
