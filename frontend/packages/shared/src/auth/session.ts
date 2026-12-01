import { computed, ref, watch } from 'vue'
import { ApiSessionError } from './api-session'
import { defineStore } from 'pinia'
import type { Pinia } from 'pinia'
import { authService, mockAuthAvailable } from './service'
import type { AuthCredentials, SessionUser } from './contracts'
import { isSessionUser } from './contracts'

export const useSessionStore = defineStore('session', () => {
  const user = ref<SessionUser | null>(null)
  const authenticated = computed(() => isSessionUser(user.value))
  const pending = ref(false)
  const sessionMessage = ref('')
  const ready = ref(false)
  // Impede que uma restauração assíncrona antiga reverta login/logout mais recentes.
  let revision = 0
  let restoration: Promise<void> | null = null
  let loginTask: Promise<SessionUser> | null = null

  async function restore() {
    if (loginTask) await loginTask.catch(() => {})
    if (!restoration) {
      const current = revision
      restoration = (async () => {
        try {
          const restored = await authService.restore()
          if (current !== revision || pending.value) return
          if (restored !== null && !isSessionUser(restored)) {
            void Promise.resolve(authService.logout()).catch(() => {})
            user.value = null
          } else user.value = restored
        } catch (error) {
          if (current === revision) {
            if (user.value && error instanceof ApiSessionError) sessionMessage.value = error.message
            void Promise.resolve(authService.logout()).catch(() => {})
            user.value = null
          }
        } finally {
          if (current === revision && !pending.value) ready.value = true
        }
      })().finally(() => { restoration = null })
    }
    await restoration
    if (!ready.value || pending.value) await restore()
  }
  async function login(credentials: AuthCredentials) {
    if (pending.value) return null
    pending.value = true
    sessionMessage.value = ''
    const current = ++revision
    try {
      loginTask = authService.login(credentials)
      const result = await loginTask
      if (current !== revision) {
        void Promise.resolve(authService.logout()).catch(() => {})
        return null
      }
      user.value = result
      ready.value = true
      return result
    } finally {
      pending.value = false
      loginTask = null
    }
  }
  async function logout() {
    revision++
    user.value = null
    ready.value = true
    await authService.logout()
  }

  async function changeRequiredPassword(credentials: AuthCredentials, next: string) {
    if (!user.value?.passwordChangeRequired) return null
    const current = revision
    try {
      await authService.changeRequiredPassword(credentials.password, next)
    } catch (error) {
      if (current === revision && error instanceof ApiSessionError && error.status === 401) user.value = null
      throw error
    }
    if (current !== revision) return null
    user.value = null
    return login({ cpf: credentials.cpf, password: next })
  }

  async function request(path: string, init?: RequestInit) {
    const current = revision
    try {
      return await authService.request(path, init)
    } catch (error) {
      if (current === revision && error instanceof ApiSessionError && error.status === 401) {
        sessionMessage.value = error.message
        user.value = null
      }
      throw error
    }
  }

  return { user, authenticated, pending, ready, sessionMessage, restore, login, logout, changeRequiredPassword, request }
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
