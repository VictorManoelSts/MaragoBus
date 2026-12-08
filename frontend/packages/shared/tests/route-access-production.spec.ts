import { afterEach, expect, it, vi } from 'vitest'
import { createPinia } from 'pinia'
import { createMemoryHistory } from 'vue-router'

afterEach(() => {
  vi.restoreAllMocks()
  vi.unstubAllEnvs()
})

it.each([
  { role: 'student', portalUrl: 'https://portal.example.test', expected: 'https://portal.example.test/login' },
  { role: 'driver', portalUrl: undefined, expected: undefined },
  { role: 'admin', portalUrl: 'https://portal.example.test/unexpected', expected: undefined },
])('respeita a configuração de navegação em produção com cookie mock de $role', async ({ role, portalUrl, expected }) => {
  vi.stubEnv('DEV', false)
  vi.stubEnv('PROD', true)
  vi.stubEnv('VITE_API_BASE_URL', undefined)
  vi.stubEnv('VITE_PORTAL_URL', portalUrl)
  vi.resetModules()
  const { createPortalRouter } = await import('../../../apps/portal/src/router')
  const { createAdminRouter } = await import('../../../apps/admin/src/router')
  const { authNavigation } = await import('../src/auth/navigation')
  const { useSessionStore } = await import('../src/auth/session')
  document.cookie = `maragobus_mock_session=mock-${role}-test; Path=/`
  const external = vi.spyOn(authNavigation, 'openExternal').mockImplementation(() => {})
  const pinia = createPinia()
  const portal = createPortalRouter(createMemoryHistory(), pinia)
  const admin = createAdminRouter(createMemoryHistory(), pinia)
  expect(portal.hasRoute('design-system')).toBe(false)
  expect(admin.hasRoute('design-system')).toBe(false)
  for (const path of ['/', '/reservas', '/motorista', '/motorista/reservas', '/design-system']) {
    await portal.push(path)
    expect(portal.currentRoute.value.name).toBe('login')
    expect(useSessionStore(pinia).authenticated).toBe(false)
  }
  await admin.push('/alunos')
  expect(admin.currentRoute.value.matched).toHaveLength(0)
  if (expected) expect(external).toHaveBeenCalledExactlyOnceWith(expected)
  else expect(external).not.toHaveBeenCalled()
})
