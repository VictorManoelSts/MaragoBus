import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import { authNavigation, externalDestination } from '../src/auth/navigation'

beforeEach(() => {
  vi.stubEnv('VITE_PORTAL_URL', undefined)
  vi.stubEnv('VITE_ADMIN_URL', undefined)
})

afterEach(() => {
  vi.restoreAllMocks()
  vi.unstubAllEnvs()
  vi.unstubAllGlobals()
})

it('usa as portas padrão somente em desenvolvimento', () => {
  expect(externalDestination('portal', '/login')).toBe('http://localhost:5173/login')
  expect(externalDestination('admin', '/')).toBe('http://localhost:5174/')
})

it('usa as origens configuradas para login e logout entre aplicações', async () => {
  vi.stubEnv('DEV', false)
  vi.stubEnv('PROD', true)
  vi.stubEnv('VITE_PORTAL_URL', ' https://portal.example.test/ ')
  vi.stubEnv('VITE_ADMIN_URL', 'https://admin.example.test:8443')
  const assign = vi.fn()
  vi.stubGlobal('window', { location: { origin: 'https://admin.example.test:8443', assign } })
  const router = { replace: vi.fn().mockResolvedValue(undefined) }
  await authNavigation.afterLogin('admin', router)
  await authNavigation.afterLogout(router)
  expect(assign.mock.calls).toEqual([['https://admin.example.test:8443/'], ['https://portal.example.test/login']])
  expect(router.replace).not.toHaveBeenCalled()
})

it.each([
  undefined, '', '   ', '//admin.example.test', 'https:admin.example.test',
  'javascript:alert(1)', 'https://admin.example.test:99999', 'https://user@admin.example.test',
  'https://admin.example.test/path', 'https://admin.example.test/?', 'https://admin.example.test/#',
])('bloqueia o redirecionamento em produção quando a configuração é %s', async value => {
  vi.stubEnv('DEV', false)
  vi.stubEnv('PROD', true)
  vi.stubEnv('VITE_ADMIN_URL', value)
  const external = vi.spyOn(authNavigation, 'openExternal').mockImplementation(() => {})
  const router = { replace: vi.fn().mockResolvedValue(undefined) }
  await authNavigation.afterLogin('admin', router)
  expect(external).not.toHaveBeenCalled()
  await authNavigation.afterLogin('driver', router)
  expect(router.replace).toHaveBeenCalledExactlyOnceWith('/motorista/reservas')
})

it('rejeita uma configuração inválida mesmo em desenvolvimento', () => {
  vi.stubEnv('VITE_PORTAL_URL', 'https://portal.example.test/path')
  expect(externalDestination('portal', '/login')).toBeUndefined()
})

it('bloqueia URLs externas fora das origens e rotas autorizadas', () => {
  vi.stubEnv('VITE_ADMIN_URL', 'https://admin.example.test')
  const assign = vi.fn()
  vi.stubGlobal('window', { location: { assign } })
  authNavigation.openExternal('https://other.example.test/login')
  authNavigation.openExternal('https://admin.example.test/login?next=https://other.example.test')
  authNavigation.openExternal('https://admin.example.test/motorista/reservas')
  expect(assign).not.toHaveBeenCalled()
})
