import { flushPromises, mount } from '@vue/test-utils'
import { createPinia, setActivePinia } from 'pinia'
import { describe, expect, it, vi } from 'vitest'
import { createMemoryHistory } from 'vue-router'
import App from '../src/App.vue'
import { createAdminRouter } from '../src/router'
import { setMockSession } from '../../../packages/shared/tests/auth-fixture'
import { createDemoCoursesService } from '../src/services/demo-courses'
import { coursesServiceKey } from '../src/stores/courses'
import type { CoursesService } from '../src/services/courses'

async function openPage(service?: CoursesService) {
  const pinia = createPinia()
  setActivePinia(pinia)
  await setMockSession('admin')
  const router = createAdminRouter(createMemoryHistory(), pinia)
  await router.push('/cursos')
  const page = mount(App, {
    attachTo: document.body,
    global: {
      plugins: [pinia, router],
      provide: service ? { [coursesServiceKey]: service } : {},
    },
  })
  return page
}

function field(label: string) {
  const element = [...document.querySelectorAll('label')].find(item => item.textContent === label)
  const control = element?.control
  if (!(control instanceof HTMLInputElement || control instanceof HTMLSelectElement)) {
    throw new Error(`Campo ausente: ${label}`)
  }
  return control
}

async function fill(label: string, value: string) {
  const control = field(label)
  control.value = value
  control.dispatchEvent(new Event(control instanceof HTMLSelectElement ? 'change' : 'input', { bubbles: true }))
  await flushPromises()
}

async function click(label: string, scope: ParentNode = document) {
  const button = [...scope.querySelectorAll('button')].find(item => (item.getAttribute('aria-label') ?? item.textContent?.trim()) === label)
  if (!button) throw new Error(`Botão ausente: ${label}`)
  button.focus()
  button.click()
  await flushPromises()
  return button
}

function dialog() {
  const element = document.querySelector('dialog[open]')
  expect(element?.getAttribute('aria-labelledby')).toBeTruthy()
  return element!
}

function row(name: string) {
  const item = [...document.querySelectorAll('li')].find(element => element.querySelector('h2')?.textContent === name)
  expect(item).toBeDefined()
  return item!
}

describe('Gestão demonstrativa de cursos', () => {
  it('carrega, pesquisa por nome e filtra a situação', async () => {
    const page = await openPage()
    expect(page.text()).toContain('Carregando cursos')
    await flushPromises()
    expect(page.text()).toContain('Dados demonstrativos')
    await fill('Pesquisar por nome', 'administracao')
    expect(row('Administração').textContent).toContain('Ativo')
    await fill('Situação', 'inactive')
    expect(page.text()).toContain('Nenhum curso corresponde')
    await click('Limpar filtros')
    expect(document.activeElement).toBe(field('Pesquisar por nome'))
    await fill('Situação', 'inactive')
    await fill('Pesquisar por nome', 'historia')
    expect(row('História').textContent).toContain('Inativo')
  })

  it('valida nome obrigatório, limite e duplicidade de curso inativo', async () => {
    const page = await openPage()
    await flushPromises()
    const opener = await click('Novo curso')
    expect(dialog().contains(document.activeElement)).toBe(true)
    await click('Salvar curso', dialog())
    const name = field('Nome')
    expect(name.getAttribute('aria-invalid')).toBe('true')
    expect(document.getElementById(name.getAttribute('aria-describedby')!)?.textContent).toContain('Informe o nome')
    expect(document.activeElement).toBe(name)
    await fill('Nome', 'a'.repeat(151))
    await click('Salvar curso', dialog())
    expect(dialog().textContent).toContain('150 caracteres')
    await fill('Nome', ' História ')
    await click('Salvar curso', dialog())
    expect(dialog().textContent).toContain('Já existe um curso com este nome')
    await fill('Nome', 'A'.repeat(150))
    await click('Salvar curso', dialog())
    expect(page.text()).toContain('Curso cadastrado')
    expect(row('A'.repeat(150)).textContent).toContain('Ativo')
    expect(document.activeElement).toBe(opener)
  })

  it('edita o nome sem considerar o próprio nome duplicado', async () => {
    await openPage()
    await flushPromises()
    const item = row('Administração')
    await click('Editar Administração', item)
    expect(field('Nome').value).toBe('Administração')
    await fill('Nome', 'História')
    await click('Salvar alterações', dialog())
    expect(dialog().textContent).toContain('Já existe um curso com este nome')
    await fill('Nome', ' Administração ')
    await click('Salvar alterações', dialog())
    expect(row('Administração')).toBe(item)
    await click('Editar Administração', item)
    await fill('Nome', 'Administração Pública')
    await click('Salvar alterações', dialog())
    expect(row('Administração Pública')).toBe(item)
  })

  it('contém o foco, permite cancelar e confirma desativação e reativação do mesmo registro', async () => {
    const page = await openPage()
    await flushPromises()
    const item = row('Administração')
    const opener = await click('Desativar Administração', item)
    const modal = dialog()
    modal.dispatchEvent(new KeyboardEvent('keydown', { key: 'Tab', shiftKey: true, cancelable: true, bubbles: true }))
    expect(document.activeElement?.textContent?.trim()).toBe('Confirmar desativação')
    modal.dispatchEvent(new Event('cancel', { cancelable: true }))
    await flushPromises()
    expect(document.querySelector('dialog[open]')).toBeNull()
    expect(document.activeElement).toBe(opener)
    expect(item.textContent).toContain('Ativo')
    await click('Desativar Administração', item)
    await click('Confirmar desativação', dialog())
    expect(page.text()).toContain('Curso desativado')
    expect(item.textContent).toContain('Inativo')
    await click('Reativar Administração', item)
    await click('Confirmar reativação', dialog())
    expect(page.text()).toContain('Curso reativado')
    expect(row('Administração')).toBe(item)
    expect(item.textContent).toContain('Ativo')
  })

  it('distingue a lista vazia de uma pesquisa sem resultados e permite o primeiro cadastro', async () => {
    const page = await openPage(createDemoCoursesService([]))
    await flushPromises()
    expect(page.text()).toContain('Nenhum curso cadastrado')
    expect(page.text()).not.toContain('Nenhum curso corresponde')
    await click('Novo curso')
    await fill('Nome', '  Letras  ')
    await click('Salvar curso', dialog())
    expect(row('Letras').textContent).toContain('Ativo')
  })

  it('permite repetir o carregamento e mantém o formulário aberto em caso de falha ao salvar', async () => {
    const demo = createDemoCoursesService()
    const service = {
      ...demo,
      list: vi.fn(demo.list).mockRejectedValueOnce(new Error('Falha na listagem')),
      create: vi.fn(demo.create).mockRejectedValueOnce(new Error('Falha no cadastro')),
    }
    const page = await openPage(service)
    await flushPromises()
    expect(page.get('[role="alert"]').text()).toContain('Não foi possível carregar os cursos')
    await click('Tentar novamente')
    expect(document.activeElement).toBe(field('Pesquisar por nome'))
    await click('Novo curso')
    await fill('Nome', 'Letras')
    await click('Salvar curso', dialog())
    expect(dialog().querySelector('[role="alert"]')?.textContent).toContain('Não foi possível salvar')
    expect(field('Nome').value).toBe('Letras')
    await click('Salvar curso', dialog())
    expect(row('Letras').textContent).toContain('Ativo')
  })

  it('leva o foco à pesquisa quando a alteração remove a linha do filtro atual', async () => {
    await openPage()
    await flushPromises()
    await fill('Situação', 'active')
    await click('Desativar Administração', row('Administração'))
    await click('Confirmar desativação', dialog())
    expect(document.activeElement).toBe(field('Pesquisar por nome'))
  })
})
