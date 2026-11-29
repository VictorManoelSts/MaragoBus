<script setup lang="ts">
import { computed, nextTick, onMounted, ref, useId } from 'vue'
import { BaseAlert, BaseBadge, BaseButton, BaseCard, BaseInput, BaseModal, BaseSelect } from '@maragobus/shared'
import { CourseValidationError } from '../services/courses'
import type { Course } from '../services/courses'
import { useCoursesStore } from '../stores/courses'

type Dialog = { kind: 'create' } | { kind: 'edit' | 'status'; course: Course }

const store = useCoursesStore()
const search = ref('')
const status = ref('all')
const currentDialog = ref<Dialog>()
const name = ref('')
const nameId = useId()
const searchId = useId()
const retryId = useId()
const nameError = ref('')
const operationError = ref('')
const feedback = ref('')
const saving = ref(false)

const statusOptions = [
  { value: 'all', label: 'Todos' },
  { value: 'active', label: 'Ativos' },
  { value: 'inactive', label: 'Inativos' },
]
function normalizeSearch(value: string) {
  return value.normalize('NFD').replace(/\p{M}/gu, '').toLocaleLowerCase('pt-BR')
}
const visibleCourses = computed(() => {
  const query = normalizeSearch(search.value.trim())
  return store.courses.filter(course =>
    (status.value === 'all' || course.active === (status.value === 'active')) &&
    normalizeSearch(course.name).includes(query),
  ).sort((first, second) => first.name.localeCompare(second.name, 'pt-BR'))
})

const confirming = computed(() => currentDialog.value?.kind === 'status')
const deactivating = computed(() => currentDialog.value?.kind === 'status' && currentDialog.value.course.active)
const dialogTitle = computed(() => {
  if (confirming.value) return deactivating.value ? 'Desativar curso' : 'Reativar curso'
  return currentDialog.value?.kind === 'edit' ? 'Editar curso' : 'Novo curso'
})

function openDialog(dialog: Dialog, event: MouseEvent) {
  if (event.currentTarget instanceof HTMLElement) event.currentTarget.focus()
  name.value = dialog.kind === 'edit' ? dialog.course.name : ''
  nameError.value = ''
  operationError.value = ''
  feedback.value = ''
  currentDialog.value = dialog
}

function closeDialog() {
  if (!saving.value) currentDialog.value = undefined
}

async function submit() {
  const dialog = currentDialog.value
  if (!dialog || saving.value) return
  saving.value = true
  nameError.value = ''
  operationError.value = ''
  try {
    if (dialog.kind === 'status') {
      await store.setActive(dialog.course.id, !dialog.course.active)
      feedback.value = dialog.course.active ? 'Curso desativado.' : 'Curso reativado.'
    } else {
      await store.save({ name: name.value }, dialog.kind === 'edit' ? dialog.course.id : undefined)
      feedback.value = dialog.kind === 'edit' ? 'Curso atualizado.' : 'Curso cadastrado.'
    }
    currentDialog.value = undefined
  } catch (error) {
    if (error instanceof CourseValidationError) {
      nameError.value = error.message
    } else {
      operationError.value = 'Não foi possível salvar a alteração. Tente novamente.'
    }
  } finally {
    saving.value = false
  }
  if (nameError.value) {
    await nextTick()
    document.getElementById(nameId)?.focus()
  }
}

function searchControl() {
  return document.getElementById(searchId)
}

async function reloadFromAction() {
  await store.load()
  await nextTick()
  if (store.listState === 'error') document.getElementById(retryId)?.focus()
  else searchControl()?.focus()
}

function resetFilters() {
  search.value = ''
  status.value = 'all'
  searchControl()?.focus()
}

onMounted(() => { void store.load() })
</script>

<template>
  <div class="space-y-6">
    <div class="flex flex-wrap items-start justify-between gap-4">
      <p class="max-w-prose text-body text-muted">
        Dados demonstrativos. As alterações duram até recarregar a página.
      </p>
      <BaseButton :disabled="store.listState !== 'ready'" @click="openDialog({ kind: 'create' }, $event)">
        Novo curso
      </BaseButton>
    </div>

    <BaseAlert v-if="feedback" variant="success">{{ feedback }}</BaseAlert>

    <BaseCard>
      <div class="grid gap-4 sm:grid-cols-[minmax(0,2fr)_minmax(0,1fr)]">
        <BaseInput :id="searchId" v-model="search" type="search" label="Pesquisar por nome" />
        <BaseSelect v-model="status" label="Situação" :options="statusOptions" />
      </div>
    </BaseCard>

    <p v-if="store.listState === 'loading'" class="text-body text-muted" role="status">Carregando cursos…</p>
    <div v-else-if="store.listState === 'error'" class="space-y-4">
      <BaseAlert variant="danger">
        Não foi possível carregar os cursos.
      </BaseAlert>
      <BaseButton :id="retryId" variant="secondary" @click="reloadFromAction()">Tentar novamente</BaseButton>
    </div>
    <BaseCard v-else-if="!store.courses.length">
      <p role="status">Nenhum curso cadastrado.</p>
    </BaseCard>
    <BaseCard v-else-if="!visibleCourses.length">
      <p role="status">Nenhum curso corresponde à pesquisa e aos filtros.</p>
      <BaseButton class="mt-3" variant="secondary" @click="resetFilters">Limpar filtros</BaseButton>
    </BaseCard>
    <ul v-else aria-label="Cursos cadastrados" class="grid gap-4 lg:grid-cols-2">
      <li v-for="course in visibleCourses" :key="course.id" class="min-w-0">
        <BaseCard class="h-full">
          <h2 class="[overflow-wrap:anywhere] text-lg font-semibold">{{ course.name }}</h2>
          <dl class="mt-3 flex flex-wrap gap-x-8 gap-y-3">
            <div>
              <dt class="text-sm text-muted">Situação</dt>
              <dd><BaseBadge :variant="course.active ? 'success' : 'neutral'">{{ course.active ? 'Ativo' : 'Inativo' }}</BaseBadge></dd>
            </div>
          </dl>
          <div class="mt-4 flex flex-wrap gap-2">
            <BaseButton variant="secondary" size="sm" :aria-label="`Editar ${course.name}`"
              @click="openDialog({ kind: 'edit', course }, $event)">Editar</BaseButton>
            <BaseButton variant="secondary" size="sm" :aria-label="`${course.active ? 'Desativar' : 'Reativar'} ${course.name}`"
              @click="openDialog({ kind: 'status', course }, $event)">
              {{ course.active ? 'Desativar' : 'Reativar' }}
            </BaseButton>
          </div>
        </BaseCard>
      </li>
    </ul>

    <BaseModal :model-value="!!currentDialog" :title="dialogTitle"
      :focus-fallback="searchControl"
      @update:model-value="closeDialog">
      <form v-if="currentDialog" class="space-y-4" novalidate @submit.prevent="submit">
        <template v-if="currentDialog.kind === 'status'">
          <p class="[overflow-wrap:anywhere]">
            {{ deactivating ? 'Desativar' : 'Reativar' }} <strong>{{ currentDialog.course.name }}</strong>?
            O registro e os vínculos existentes serão preservados.
          </p>
        </template>
        <template v-else>
          <BaseInput :id="nameId" v-model="name" label="Nome" required :error="nameError" :disabled="saving" />
        </template>
        <BaseAlert v-if="operationError" variant="danger">{{ operationError }}</BaseAlert>
        <div class="flex flex-wrap justify-end gap-2">
          <BaseButton variant="secondary" :disabled="saving" @click="closeDialog">Cancelar</BaseButton>
          <BaseButton type="submit" :loading="saving">
            {{ confirming ? (deactivating ? 'Confirmar desativação' : 'Confirmar reativação')
              : (currentDialog.kind === 'edit' ? 'Salvar alterações' : 'Salvar curso') }}
          </BaseButton>
        </div>
      </form>
    </BaseModal>
  </div>
</template>
