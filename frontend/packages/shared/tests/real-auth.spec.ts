import { afterEach, expect, it, vi } from 'vitest'

afterEach(() => {
  vi.unstubAllEnvs()
  vi.unstubAllGlobals()
})

async function setup() {
  vi.stubEnv('VITE_API_BASE_URL', 'http://localhost:8080/api')
  vi.resetModules()
  const fetcher = vi.fn<typeof fetch>()
  vi.stubGlobal('fetch', fetcher)
  const { authService, mockAuthAvailable } = await import('../src/auth/service')
  expect(mockAuthAvailable).toBe(false)
  return { authService, fetcher }
}

const tokens = { accessToken: 'test-access', refreshToken: 'test-refresh', tokenType: 'Bearer', expiresIn: 900 }
const metadata = (tipoUsuario: string, alteracaoSenhaObrigatoria = false) => ({
  id: '7d5e3c44-6646-4536-ada5-21d54cb463e2', nome: 'Pessoa de teste', tipoUsuario, alteracaoSenhaObrigatoria,
})
const credentials = { cpf: '52998224725', password: 'test-only' }

it.each(['rede', 'timeout', 408, 503, 'resposta inválida'])('bloqueia operações e permite restaurar após falha %s', async failure => {
  const { fetcher } = await setup()
  const { createPinia } = await import('pinia')
  const { useSessionStore } = await import('../src/auth/session')
  const session = useSessionStore(createPinia())
  fetcher.mockResolvedValueOnce(Response.json(tokens)).mockResolvedValueOnce(Response.json(metadata('ALUNO')))
  await session.login(credentials)
  if (typeof failure === 'number') fetcher.mockResolvedValueOnce(new Response(null, { status: failure }))
  else if (failure === 'resposta inválida') fetcher.mockResolvedValueOnce(Response.json(metadata('DESCONHECIDO')))
  else if (failure === 'timeout') fetcher.mockRejectedValueOnce(new DOMException('Timeout', 'TimeoutError'))
  else fetcher.mockRejectedValueOnce(new TypeError())
  await session.restore()
  expect(session.user?.role).toBe('student')
  expect(session.authenticated).toBe(false)
  expect(session.sessionMessage).toBeTruthy()
  await expect(session.request('/api/alunos/me/perfil')).rejects.toBeDefined()
  expect(fetcher).toHaveBeenCalledTimes(3)
  fetcher.mockResolvedValueOnce(Response.json(metadata('ALUNO', true)))
  await session.restore()
  expect(session.authenticated).toBe(true)
  expect(session.user?.passwordChangeRequired).toBe(true)
  expect(session.sessionMessage).toBe('')
})

it('informa falha de revogação e mantém a sessão local encerrada', async () => {
  const { fetcher } = await setup()
  const { createPinia } = await import('pinia')
  const { useSessionStore } = await import('../src/auth/session')
  const session = useSessionStore(createPinia())
  fetcher.mockResolvedValueOnce(Response.json(tokens)).mockResolvedValueOnce(Response.json(metadata('ADMIN')))
    .mockRejectedValueOnce(new TypeError())
  await session.login(credentials)
  const results = Promise.all([session.logout(), session.logout()])
  expect(session.authenticated).toBe(false)
  await expect(results).resolves.toEqual([false, false])
  await session.restore()
  expect(session.user).toBeNull()
  expect(session.sessionMessage).toContain('revogação')
  expect(fetcher).toHaveBeenCalledTimes(3)
})

it('oculta a área protegida no Admin, permite recuperar e mostra a falha de revogação no login', async () => {
  const { fetcher } = await setup()
  const { createPinia } = await import('pinia')
  const { createMemoryHistory } = await import('vue-router')
  const { flushPromises, mount } = await import('@vue/test-utils')
  const { createAdminRouter } = await import('../../../apps/admin/src/router')
  const { default: AdminApp } = await import('../../../apps/admin/src/App.vue')
  const { useSessionStore } = await import('../src/auth/session')
  const pinia = createPinia()
  const router = createAdminRouter(createMemoryHistory(), pinia)
  const session = useSessionStore(pinia)
  fetcher.mockImplementation(async path => {
    if (String(path).endsWith('/login')) return Response.json(tokens)
    if (String(path).endsWith('/logout')) return new Response(null, { status: 503 })
    return Response.json(metadata('ADMIN'))
  })
  await session.login(credentials)
  await router.push('/perfil')
  expect(router.currentRoute.value.name).toBe('profile')
  const wrapper = mount(AdminApp, { global: { plugins: [pinia, router] } })
  try {
    fetcher.mockRejectedValueOnce(new TypeError())
    await session.restore()
    await flushPromises()
    expect(wrapper.get('[role="alert"]').text()).toContain('confirmar a sessão')
    expect(wrapper.findAll('button').map(button => button.text())).toEqual(['Tentar novamente', 'Sair'])
    await wrapper.get('button').trigger('click')
    await flushPromises()
    expect(router.currentRoute.value.name).toBe('profile')
    expect(wrapper.text()).toContain('Pessoa de teste')
    await wrapper.findAll('button').find(button => button.text() === 'Sair')!.trigger('click')
    await vi.waitFor(() => {
      expect(router.currentRoute.value.name).toBe('admin-login')
      expect(wrapper.get('[role="alert"]').text()).toContain('revogação')
    })
  } finally {
    wrapper.unmount()
  }
})

it.each([['ADMIN', 'admin'], ['ALUNO', 'student'], ['MOTORISTA', 'driver']])(
  'carrega a identidade autenticada de %s', async (tipo, role) => {
    const { authService, fetcher } = await setup()
    fetcher.mockResolvedValueOnce(Response.json(tokens)).mockResolvedValueOnce(Response.json(metadata(tipo)))
    await expect(authService.login(credentials)).resolves.toMatchObject({ role, name: 'Pessoa de teste' })
    expect(fetcher.mock.calls[1]?.[0]).toBe('http://localhost:8080/api/auth/session')
    expect(new Headers(fetcher.mock.calls[1]?.[1]?.headers).get('Authorization')).toBe('Bearer test-access')
  },
)

it('não aceita credenciais inválidas nem tenta obter o perfil em seguida', async () => {
  const { authService, fetcher } = await setup()
  fetcher.mockResolvedValueOnce(new Response(null, { status: 401 }))
  await expect(authService.login(credentials)).rejects.toMatchObject({ status: 401 })
  expect(fetcher).toHaveBeenCalledTimes(1)
})

it.each([
  ['ALUNO', '/', 'home'],
  ['MOTORISTA', '/motorista/reservas', 'driver-reservations'],
])('libera somente as páginas do perfil %s', async (tipo, destination, name) => {
  const { fetcher } = await setup()
  const { createPinia } = await import('pinia')
  const { createMemoryHistory } = await import('vue-router')
  const { createPortalRouter } = await import('../../../apps/portal/src/router')
  const { useSessionStore } = await import('../src/auth/session')
  const pinia = createPinia()
  const router = createPortalRouter(createMemoryHistory(), pinia)
  fetcher.mockImplementation(async path => String(path).endsWith('/login')
    ? Response.json(tokens) : Response.json(metadata(tipo)))
  await router.push(destination)
  expect(router.currentRoute.value.name).toBe('login')
  await useSessionStore(pinia).login(credentials)
  await router.push(tipo === 'ALUNO' ? '/motorista/reservas' : '/reservas')
  expect(router.currentRoute.value.name).toBe(name)
})

it('apresenta a troca obrigatória, autentica novamente e abre o Admin na sua própria origem', async () => {
  const { fetcher } = await setup()
  const { createPinia } = await import('pinia')
  const { createMemoryHistory } = await import('vue-router')
  const { flushPromises, mount } = await import('@vue/test-utils')
  const { createAdminRouter } = await import('../../../apps/admin/src/router')
  const { default: AdminApp } = await import('../../../apps/admin/src/App.vue')
  const { authNavigation } = await import('../src/auth/navigation')
  const external = vi.spyOn(authNavigation, 'openExternal').mockImplementation(() => {})
  let restricted = true
  fetcher.mockImplementation(async (path, init) => {
    if (String(path).endsWith('/alterar-senha')) {
      expect(JSON.parse(String(init?.body))).toEqual({ senhaAtual: 'test-only', novaSenha: 'new-test-only' })
      restricted = false
      return new Response(null, { status: 204 })
    }
    if (String(path).endsWith('/login')) {
      if (!restricted) expect(JSON.parse(String(init?.body)).senha).toBe('new-test-only')
      return Response.json(tokens)
    }
    return Response.json(metadata('ADMIN', restricted))
  })
  const pinia = createPinia()
  const router = createAdminRouter(createMemoryHistory(), pinia)
  await router.push('/alunos')
  expect(router.currentRoute.value.name).toBe('admin-login')
  const wrapper = mount(AdminApp, { global: { plugins: [pinia, router] } })
  await wrapper.get('#login-cpf').setValue(credentials.cpf)
  await wrapper.get('#login-password').setValue(credentials.password)
  await wrapper.get('form').trigger('submit')
  await flushPromises()
  expect(wrapper.find('#new-password').exists()).toBe(true)
  await router.push('/alunos')
  expect(router.currentRoute.value.name).toBe('admin-login')
  await wrapper.get('#new-password').setValue('new-test-only')
  await wrapper.get('form').trigger('submit')
  await flushPromises()
  await vi.waitFor(() => expect(router.currentRoute.value.name).toBe('home'))
  expect(external).not.toHaveBeenCalled()
  external.mockRestore()
})

it.each(['https://admin.example.test', 'https://admin.example.test/invalid'])(
  'Portal respeita a origem configurada do Admin no login sem transportar tokens (%s)',
  async adminUrl => {
    vi.stubEnv('DEV', false)
    vi.stubEnv('PROD', true)
    vi.stubEnv('VITE_ADMIN_URL', adminUrl)
    const { fetcher } = await setup()
    const { createPinia } = await import('pinia')
    const { createMemoryHistory } = await import('vue-router')
    const { flushPromises, mount } = await import('@vue/test-utils')
    const { createPortalRouter } = await import('../../../apps/portal/src/router')
    const { default: PortalApp } = await import('../../../apps/portal/src/App.vue')
    const { authNavigation } = await import('../src/auth/navigation')
    const { useSessionStore } = await import('../src/auth/session')
    const external = vi.spyOn(authNavigation, 'openExternal').mockImplementation(() => {})
    fetcher.mockResolvedValueOnce(Response.json(tokens))
      .mockResolvedValueOnce(Response.json(metadata('ADMIN')))
      .mockResolvedValueOnce(new Response(null, { status: 204 }))
    const pinia = createPinia()
    const router = createPortalRouter(createMemoryHistory(), pinia)
    await router.push({ path: '/login', query: { next: 'https://other.example.test' } })
    const wrapper = mount(PortalApp, { global: { plugins: [pinia, router] } })
    const link = wrapper.find('a')
    const valid = adminUrl === 'https://admin.example.test'
    if (valid) expect(link.attributes('href')).toBe('https://admin.example.test/login')
    else expect(link.exists()).toBe(false)
    await wrapper.get('#login-cpf').setValue(credentials.cpf)
    await wrapper.get('#login-password').setValue(credentials.password)
    await wrapper.get('form').trigger('submit')
    await flushPromises()
    if (valid) expect(external).toHaveBeenCalledExactlyOnceWith('https://admin.example.test/login')
    else {
      expect(external).not.toHaveBeenCalled()
      expect(wrapper.get('[role="alert"]').text()).toContain('A navegação para a outra aplicação está indisponível')
    }
    expect(useSessionStore(pinia).authenticated).toBe(false)
    external.mockRestore()
  },
)

it('remove a sessão do store quando a API rejeita a renovação', async () => {
  const { fetcher } = await setup()
  const { createPinia } = await import('pinia')
  const { useSessionStore } = await import('../src/auth/session')
  const session = useSessionStore(createPinia())
  fetcher.mockResolvedValueOnce(Response.json(tokens)).mockResolvedValueOnce(Response.json(metadata('ALUNO')))
    .mockResolvedValueOnce(new Response(null, { status: 401 })).mockResolvedValueOnce(new Response(null, { status: 401 }))
  await session.login(credentials)
  await expect(session.request('/api/alunos/me/perfil')).rejects.toMatchObject({ status: 401 })
  expect(session.authenticated).toBe(false)
  expect(session.user).toBeNull()
  expect(session.unavailable).toBe(false)
  expect(session.sessionMessage).toContain('expirada')
  await session.restore()
  expect(fetcher).toHaveBeenCalledTimes(4)
})

it('desabilita o envio enquanto aguarda e mantém os campos quando as credenciais são rejeitadas', async () => {
  const { fetcher } = await setup()
  const { createPinia } = await import('pinia')
  const { createMemoryHistory } = await import('vue-router')
  const { flushPromises, mount } = await import('@vue/test-utils')
  const { createPortalRouter } = await import('../../../apps/portal/src/router')
  const { default: PortalApp } = await import('../../../apps/portal/src/App.vue')
  const pinia = createPinia()
  const router = createPortalRouter(createMemoryHistory(), pinia)
  let resolve!: (response: Response) => void
  fetcher.mockImplementationOnce(() => new Promise<Response>(done => { resolve = done }))
  await router.push('/login')
  const wrapper = mount(PortalApp, { global: { plugins: [pinia, router] } })
  await wrapper.get('#login-cpf').setValue(credentials.cpf)
  await wrapper.get('#login-password').setValue(credentials.password)
  await wrapper.get('form').trigger('submit')
  await flushPromises()
  expect(wrapper.get('button[type="submit"]').attributes('disabled')).toBeDefined()
  resolve(new Response(null, { status: 401 }))
  await flushPromises()
  expect(wrapper.get('[role="alert"]').text()).toContain('CPF ou senha incorretos')
  expect((wrapper.get('#login-cpf').element as HTMLInputElement).value).toBe('529.982.247-25')
  expect((wrapper.get('#login-password').element as HTMLInputElement).value).toBe(credentials.password)
})
