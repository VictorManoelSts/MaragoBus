import type { AuthCredentials } from './contracts'

interface TokenPair {
  accessToken: string
  refreshToken: string
}

export class ApiSessionError extends Error {
  constructor(readonly status: number, message: string) {
    super(message)
    this.name = 'ApiSessionError'
  }
}

function expired() {
  return new ApiSessionError(401, 'Sessão expirada. Entre novamente.')
}

// Each client keeps its credentials in memory for the lifetime of its page.
export function createApiSession(baseUrl: string, fetcher: typeof fetch = fetch) {
  const base = new URL(baseUrl, window.location.origin)
  if (!['http:', 'https:'].includes(base.protocol) || base.username || base.password) {
    throw new TypeError('Origem inválida para a API.')
  }
  let tokens: TokenPair | undefined
  let revision = 0
  let refresh: Promise<TokenPair> | undefined

  function clear() {
    revision++
    tokens = undefined
    refresh = undefined
  }

  async function send(path: string, init: RequestInit = {}, accessToken?: string) {
    const url = new URL(path, base.origin)
    if (url.origin !== base.origin || !url.pathname.startsWith('/api/')) {
      throw new TypeError('A requisição deve apontar para a API do MaragoBus.')
    }
    const headers = new Headers(init.headers)
    headers.delete('Authorization')
    if (accessToken) headers.set('Authorization', `Bearer ${accessToken}`)
    try {
      return await fetcher(url.href, { ...init, headers, credentials: 'omit', redirect: 'error' })
    } catch {
      throw new ApiSessionError(0, 'Não foi possível conectar à API.')
    }
  }

  function post(path: string, body: object, accessToken?: string) {
    return send(path, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(body),
    }, accessToken)
  }

  async function readTokens(response: Response, unauthorized: () => ApiSessionError): Promise<TokenPair> {
    if (response.status === 401) throw unauthorized()
    if (!response.ok) throw new ApiSessionError(response.status, 'A API não concluiu a autenticação.')
    const payload: unknown = await response.json().catch(() => null)
    const pair = payload as Partial<TokenPair & { tokenType: string }> | null
    if (pair?.tokenType !== 'Bearer' || typeof pair.accessToken !== 'string' || !pair.accessToken
        || typeof pair.refreshToken !== 'string' || !pair.refreshToken) {
      throw new ApiSessionError(502, 'A API retornou uma sessão inválida.')
    }
    return { accessToken: pair.accessToken, refreshToken: pair.refreshToken }
  }

  function renew(current: number, previous: TokenPair) {
    if (current !== revision || !tokens) throw expired()
    if (tokens !== previous) return Promise.resolve(tokens)
    if (!refresh) {
      refresh = (async () => {
        try {
          const next = await readTokens(await post('/api/auth/refresh', { refreshToken: previous.refreshToken }), expired)
          if (current !== revision) throw expired()
          tokens = next
          return next
        } catch (error) {
          // The server may already have rotated the token. Reusing it could revoke the session.
          if (current === revision) clear()
          throw error
        } finally {
          if (current === revision) refresh = undefined
        }
      })()
    }
    return refresh
  }

  async function login({ cpf, password }: AuthCredentials) {
    clear()
    const current = revision
    const next = await readTokens(await post('/api/auth/login', { cpf, senha: password }),
      () => new ApiSessionError(401, 'CPF ou senha incorretos.'))
    if (current !== revision) throw expired()
    tokens = next
  }

  async function request(path: string, init: RequestInit = {}) {
    const current = revision
    const previous = tokens
    if (!previous) throw expired()
    const response = await send(path, init, previous.accessToken)
    if (current !== revision) throw expired()
    if (response.status !== 401) return response
    const next = await renew(current, previous)
    const retried = await send(path, init, next.accessToken)
    if (current !== revision) throw expired()
    if (retried.status === 401) {
      clear()
      throw expired()
    }
    return retried
  }

  async function logout() {
    const current = revision
    try {
      if (tokens) {
        const response = await request('/api/auth/logout', { method: 'POST' })
        if (!response.ok) throw new ApiSessionError(response.status, 'A API não confirmou a saída.')
      }
    } finally {
      if (current === revision) clear()
    }
  }

  async function changeRequiredPassword(senhaAtual: string, novaSenha: string) {
    const current = revision
    const response = await request('/api/auth/alterar-senha', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ senhaAtual, novaSenha }),
    })
    if (!response.ok) throw new ApiSessionError(response.status, 'A API não confirmou a troca de senha.')
    if (current === revision) clear()
  }

  return { login, request, logout, changeRequiredPassword, hasSession: () => tokens !== undefined }
}
