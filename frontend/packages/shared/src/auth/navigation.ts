import type { AuthRole } from './contracts'
import type { ApplicationId } from '../types'

const allowedPaths = {
  portal: ['/', '/login', '/motorista/reservas'],
  admin: ['/', '/login'],
} satisfies Record<ApplicationId, string[]>

type AuthPath = '/' | '/login' | '/motorista/reservas'
type AuthDestination = { application: ApplicationId; path: AuthPath }
type AuthRouter = { replace(path: string): Promise<unknown> }

function applicationOrigin(application: ApplicationId): string | undefined {
  const configured = application === 'portal' ? import.meta.env.VITE_PORTAL_URL : import.meta.env.VITE_ADMIN_URL
  const value = configured?.trim()
  if (!value) {
    if (import.meta.env.DEV && !import.meta.env.PROD) {
      return application === 'portal' ? 'http://localhost:5173' : 'http://localhost:5174'
    }
    return undefined
  }

  // Accept only an HTTP(S) authority and an optional trailing slash.
  if (!/^https?:\/\/[^/?#\\@\s\u0000-\u001f\u007f]+\/?$/i.test(value)) return undefined
  try {
    return new URL(value).origin
  } catch {
    return undefined
  }
}

export function externalDestination(application: ApplicationId, path: AuthPath): string | undefined {
  if (!allowedPaths[application].includes(path)) return undefined
  const origin = applicationOrigin(application)
  return origin ? origin + path : undefined
}

export function profileDestination(role: AuthRole): AuthDestination {
  if (role === 'admin') return { application: 'admin', path: '/' }
  return { application: 'portal', path: role === 'driver' ? '/motorista/reservas' : '/' }
}

export const authNavigation = {
  openExternal(url: string) {
    const applications = ['portal', 'admin'] as const
    const allowed = applications.some(application => {
      const origin = applicationOrigin(application)
      return origin && allowedPaths[application].some(path => url === origin + path)
    })
    if (allowed) window.location.assign(url)
  },
  redirectExternal(application: ApplicationId, path: AuthPath): boolean {
    const url = externalDestination(application, path)
    if (!url) return false
    authNavigation.openExternal(url)
    return true
  },
  async afterLogin(role: AuthRole, router: AuthRouter): Promise<boolean> {
    const destination = profileDestination(role)
    if (destination.application === 'admin') return authNavigation.redirectExternal('admin', destination.path)
    await router.replace(destination.path)
    return true
  },
  async afterLogout(router: AuthRouter) {
    if (window.location.origin === applicationOrigin('portal')) await router.replace('/login')
    else authNavigation.redirectExternal('portal', '/login')
  },
}
