import type { AuthCredentials } from './contracts'
import { connectionError, HttpError, readHttpError } from '../api/http-error'

interface TokenPair {
  accessToken: string
  refreshToken: string
}

export class ApiSessionError extends HttpError {
  constructor(...args: ConstructorParameters<typeof HttpError>) {
    super(...args)
    this.name = 'ApiSessionError'
  }
}

export function isExpiredSession(error: unknown): error is ApiSessionError {
  return error instanceof ApiSessionError && error.status === 401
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
      const timeout = AbortSignal.timeout(15_000)
      const signal = init.signal ? AbortSignal.any([init.signal, timeout]) : timeout
      return await fetcher(url.href, { ...init, signal, headers, credentials: 'omit', redirect: 'error' })
    } catch {
      if (init.signal?.aborted) throw init.signal.reason
      throw connectionError(ApiSessionError)
    }
  }

  function post(path: string, body: object, accessToken?: string) {
    return send(path, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(body),
    }, accessToken)
  }

  async function readTokens(response: Response, unauthorizedMessage?: string): Promise<TokenPair> {
    if (!response.ok) throw await readHttpError(response, { ErrorType: ApiSessionError, unauthorizedMessage })
    const payload: unknown = await response.json().catch(() => null)
    const pair = payload as Partial<TokenPair & { tokenType: string }> | null
    if (pair?.tokenType !== 'Bearer' || typeof pair.accessToken !== 'string' || !pair.accessToken
        || typeof pair.refreshToken !== 'string' || !pair.refreshToken) {
      throw new ApiSessionError(502, 'A API retornou uma sessão inválida.')
    }
    return { accessToken: pair.accessToken, refreshToken: pair.refreshToken }
  }

  async function refreshTokens(previous: TokenPair) {
    return readTokens(await post('/api/auth/refresh', { refreshToken: previous.refreshToken }))
  }

  function renew(current: number, previous: TokenPair) {
    if (current !== revision || !tokens) throw expired()
    if (tokens !== previous) return Promise.resolve(tokens)
    if (!refresh) {
      refresh = (async () => {
        try {
          const next = await refreshTokens(previous)
          if (current === revision) tokens = next
          return next
        } catch (error) {
          if (current === revision && isExpiredSession(error)) clear()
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
      'CPF ou senha incorretos.')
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
    if (current !== revision) throw expired()
    const retried = await send(path, init, next.accessToken)
    if (current !== revision) throw expired()
    if (retried.status === 401) {
      clear()
      throw await readHttpError(retried, { ErrorType: ApiSessionError })
    }
    return retried
  }

  async function logout() {
    const previous = tokens
    const renewal = refresh
    clear()
    if (!previous) return

    const revoke = (pair: TokenPair) => send('/api/auth/logout', { method: 'POST' }, pair.accessToken)
    let response = await revoke(previous)
    if (response.status === 401) {
      response = await revoke(await (renewal ?? refreshTokens(previous)))
    }
    if (!response.ok) throw await readHttpError(response, { ErrorType: ApiSessionError })
  }

  async function changeRequiredPassword(senhaAtual: string, novaSenha: string) {
    const current = revision
    const response = await request('/api/auth/alterar-senha', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ senhaAtual, novaSenha }),
    })
    if (!response.ok) throw await readHttpError(response, { ErrorType: ApiSessionError })
    if (current === revision) clear()
  }

  return { login, request, logout, changeRequiredPassword, hasSession: () => tokens !== undefined }
}
