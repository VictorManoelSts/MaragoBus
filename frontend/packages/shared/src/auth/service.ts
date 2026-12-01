import { ApiSessionError, createApiSession } from './api-session'
import { AuthError } from './contracts'
import type { AuthCredentials, AuthRole, SessionUser } from './contracts'
import { clearDriverDemoSession } from './driver-demo'
import { clearStudentDemoSession, studentDemoSelection } from './student-demo'

const configuredApi = import.meta.env.VITE_API_BASE_URL?.trim()
export const mockAuthAvailable = import.meta.env.DEV && !import.meta.env.PROD
  && typeof window !== 'undefined' && window.location.hostname === 'localhost'
  && (import.meta.env.VITE_AUTH_DEMO === '1' || (import.meta.env.MODE === 'test' && !configuredApi))
const apiBase = configuredApi || (import.meta.env.DEV && !import.meta.env.PROD ? 'http://localhost:8080' : '')
export const realAuthAvailable = !mockAuthAvailable && Boolean(apiBase)

const roles = { ALUNO: 'student', MOTORISTA: 'driver', ADMIN: 'admin' } satisfies Record<string, AuthRole>
let client: ReturnType<typeof createApiSession> | undefined
function realClient() {
  if (!realAuthAvailable) throw new AuthError('Autenticação indisponível neste ambiente.')
  return client ??= createApiSession(apiBase)
}

async function readSession(): Promise<SessionUser> {
  const response = await realClient().request('/api/auth/session')
  if (!response.ok) {
    throw new ApiSessionError(response.status, response.status === 403
      ? 'Acesso à sessão negado.' : 'Não foi possível consultar a sessão.')
  }
  const data = await response.json().catch(() => null)
  if (typeof data?.id !== 'string' || !data.id || typeof data.nome !== 'string' || !data.nome.trim()
      || typeof data.tipoUsuario !== 'string' || !Object.hasOwn(roles, data.tipoUsuario) || typeof data.alteracaoSenhaObrigatoria !== 'boolean') {
    throw new ApiSessionError(502, 'A API retornou uma sessão inválida.')
  }
  return { id: data.id, name: data.nome, role: roles[data.tipoUsuario as keyof typeof roles],
    passwordChangeRequired: data.alteracaoSenhaObrigatoria }
}

export const authService = {
  async login(credentials: AuthCredentials): Promise<SessionUser> {
    if (mockAuthAvailable) return (await import('./mock')).mockAuthService.login(credentials)
    const session = realClient()
    await session.login(credentials)
    try {
      return await readSession()
    } catch (error) {
      await session.logout().catch(() => {})
      throw error
    }
  },
  async restore(): Promise<SessionUser | null> {
    if (mockAuthAvailable) return (await import('./mock')).mockAuthService.restore()
    if (!client?.hasSession()) return null
    return readSession()
  },
  request(path: string, init?: RequestInit) {
    return realClient().request(path, init)
  },
  changeRequiredPassword(current: string, next: string) {
    return realClient().changeRequiredPassword(current, next)
  },
  logout() {
    if (!mockAuthAvailable) return client?.logout()
    if (studentDemoSelection()) clearStudentDemoSession()
    else if (!clearDriverDemoSession()) {
      document.cookie = 'maragobus_mock_session=; Path=/; SameSite=Lax; Max-Age=0'
    }
  },
}
