import { computed, ref, watch } from 'vue'
import { ApiSessionError, isExpiredSession } from './api-session'
import { defineStore } from 'pinia'
import type { Pinia } from 'pinia'
import { authService, mockAuthAvailable } from './service'
import type { AuthCredentials, SessionUser } from './contracts'
import { isSessionUser } from './contracts'

export const useSessionStore = defineStore('session', () => {
  const user = ref<SessionUser | null>(null)
  const unavailable = ref(false)
  const restoring = ref(false)
  const authenticated = computed(() => !unavailable.value && isSessionUser(user.value))
  const pending = ref(false)
  const sessionMessage = ref('')
  const ready = ref(false)
  // Impede que uma restauração assíncrona antiga reverta login/logout mais recentes.
  let revision = 0
  let restoration: Promise<void> | null = null
  let loginTask: Promise<SessionUser> | null = null
  let logoutTask: { revision: number; result: Promise<boolean> } | undefined

  function suspendSession() {
    unavailable.value = true
    sessionMessage.value = 'Não foi possível confirmar a sessão. Tente restaurá-la novamente.'
  }

  function handleSessionFailure(error: unknown) {
    if (isExpiredSession(error)) {
      revision++
      user.value = null
      unavailable.value = false
      sessionMessage.value = error.message
      ready.value = true
    } else {
      suspendSession()
    }
  }

  async function restore() {
    if (loginTask) await loginTask.catch(() => {})
    if (!restoration) {
      const current = revision
      restoring.value = true
      restoration = (async () => {
        try {
          const restored = await authService.restore()
          if (current !== revision || pending.value) return
          if (restored !== null && !isSessionUser(restored)) {
            void Promise.resolve(authService.logout()).catch(() => {})
            user.value = null
          } else {
            user.value = restored
            if (restored || unavailable.value) sessionMessage.value = ''
            unavailable.value = false
          }
        } catch (error) {
          if (current === revision) handleSessionFailure(error)
        } finally {
          if (current === revision && !pending.value) ready.value = true
        }
      })().finally(() => {
        restoration = null
        restoring.value = false
      })
    }
    await restoration
    if (!ready.value || pending.value) await restore()
  }
  async function login(credentials: AuthCredentials) {
    if (pending.value) return null
    pending.value = true
    sessionMessage.value = ''
    unavailable.value = false
    user.value = null
    const current = ++revision
    try {
      loginTask = authService.login(credentials)
      const result = await loginTask
      if (current !== revision) {
        if (mockAuthAvailable) void Promise.resolve(authService.logout()).catch(() => {})
        return null
      }
      user.value = result
      ready.value = true
      return result
    } catch (error) {
      if (current === revision && authService.hasApiSession()) handleSessionFailure(error)
      throw error
    } finally {
      pending.value = false
      loginTask = null
    }
  }
  function logout() {
    if (logoutTask?.revision === revision) return logoutTask.result
    const current = ++revision
    user.value = null
    unavailable.value = false
    sessionMessage.value = ''
    ready.value = true
    const result = (async () => {
      try {
        await authService.logout()
        return true
      } catch {
        if (current === revision) {
          sessionMessage.value = 'Você saiu desta aplicação, mas não foi possível confirmar a revogação da sessão no servidor.'
        }
        return false
      }
    })().finally(() => {
      if (logoutTask?.revision === current) logoutTask = undefined
    })
    logoutTask = { revision: current, result }
    return result
  }

  async function changeRequiredPassword(credentials: AuthCredentials, next: string) {
    if (!authenticated.value || !user.value?.passwordChangeRequired) return null
    const current = revision
    try {
      await authService.changeRequiredPassword(credentials.password, next)
    } catch (error) {
      if (current === revision && error instanceof ApiSessionError
          && (error.status === 401 || error.status === 0 || error.status === 408 || error.status >= 500)) {
        handleSessionFailure(error)
      }
      throw error
    }
    if (current !== revision) return null
    user.value = null
    return login({ cpf: credentials.cpf, password: next })
  }

  async function request(path: string, init?: RequestInit) {
    if (unavailable.value) throw new ApiSessionError(0, sessionMessage.value)
    if (!authenticated.value) throw new ApiSessionError(401, 'Sessão expirada. Entre novamente.')
    if (user.value?.passwordChangeRequired) throw new ApiSessionError(403, 'Altere sua senha antes de continuar.')
    const current = revision
    try {
      const response = await authService.request(path, init)
      if (current === revision && (response.status === 408 || response.status >= 500)) {
        suspendSession()
      }
      return response
    } catch (error) {
      if (current === revision && error instanceof ApiSessionError) handleSessionFailure(error)
      throw error
    }
  }

  return { user, authenticated, pending, ready, unavailable, restoring, sessionMessage, restore, login, logout,
    changeRequiredPassword, request }
})

export function startSessionSync(pinia: Pinia, onChange?: () => void): () => void {
  const session = useSessionStore(pinia)
  const restore = async () => {
    const before = session.user && `${session.user.id}:${session.user.role}`
    await session.restore()
    const after = session.user && `${session.user.id}:${session.user.role}`
    if (before !== after) onChange?.()
  }
  restore()
  if (!mockAuthAvailable) {
    return watch(() => Boolean(session.user), (active, previous) => {
      if (previous && !active) onChange?.()
    })
  }
  window.addEventListener('focus', restore)
  document.addEventListener('visibilitychange', restore)
  const timer = window.setInterval(restore, 1000)
  return () => {
    window.clearInterval(timer)
    window.removeEventListener('focus', restore)
    document.removeEventListener('visibilitychange', restore)
  }
}
