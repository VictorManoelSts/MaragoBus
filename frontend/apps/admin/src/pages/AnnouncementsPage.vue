<script setup lang="ts">
import { computed, nextTick, onMounted, ref, useId } from 'vue'
import {
  BaseAlert,
  BaseBadge,
  BaseButton,
  BaseCard,
  BaseInput,
  BaseModal,
  BaseSelect,
  type AvisoAdministrativoResponse,
  type EscopoAviso,
} from '@maragobus/shared'
import { useAdminAnnouncementsStore } from '../stores/announcements'

type Dialog =
  | { kind: 'create' }
  | { kind: 'archive'; announcement: AvisoAdministrativoResponse }

const store = useAdminAnnouncementsStore()

const search = ref('')
const includeArchivedModel = ref(false)
const currentDialog = ref<Dialog>()

const titulo = ref('')
const conteudo = ref('')
const escopo = ref<EscopoAviso>('GERAL')
const faculdadeDestinoId = ref('')

const titleError = ref('')
const contentError = ref('')
const collegeError = ref('')
const operationError = ref('')
const feedback = ref('')

const searchId = useId()
const retryId = useId()
const tituloId = useId()
const conteudoId = useId()
const faculdadeId = useId()

const scopeOptions = [
  { value: 'GERAL', label: 'Geral (todos os alunos)' },
  { value: 'POR_FACULDADE', label: 'Por faculdade' },
]

function normalizeText(value: string) {
  return value.normalize('NFD').replace(/\p{M}/gu, '').toLocaleLowerCase('pt-BR')
}

const visibleAnnouncements = computed(() => {
  const query = normalizeText(search.value.trim())
  if (!query) return store.items
  return store.items.filter(item =>
    normalizeText(item.titulo).includes(query) ||
    normalizeText(item.conteudo).includes(query) ||
    normalizeText(item.faculdadeDestinoNome ?? '').includes(query),
  )
})

function searchControl() {
  return document.getElementById(searchId)
}

function openCreateDialog(event: MouseEvent) {
  if (event.currentTarget instanceof HTMLElement) event.currentTarget.focus()
  titulo.value = ''
  conteudo.value = ''
  escopo.value = 'GERAL'
  faculdadeDestinoId.value = ''
  titleError.value = ''
  contentError.value = ''
  collegeError.value = ''
  operationError.value = ''
  feedback.value = ''
  currentDialog.value = { kind: 'create' }
}

function openArchiveDialog(announcement: AvisoAdministrativoResponse, event: MouseEvent) {
  if (event.currentTarget instanceof HTMLElement) event.currentTarget.focus()
  operationError.value = ''
  feedback.value = ''
  currentDialog.value = { kind: 'archive', announcement }
}

function closeDialog() {
  const busy = store.submitting || store.archivingId !== null
  if (!busy) currentDialog.value = undefined
}

async function onIncludeArchivedChange() {
  await store.load(includeArchivedModel.value)
}

async function reloadFromAction() {
  await store.load(includeArchivedModel.value)
  await nextTick()
  if (store.listState === 'error') document.getElementById(retryId)?.focus()
  else searchControl()?.focus()
}

function validateCreateForm(): boolean {
  titleError.value = ''
  contentError.value = ''
  collegeError.value = ''

  const trimmedTitle = titulo.value.trim()
  const trimmedContent = conteudo.value.trim()
  const trimmedCollege = faculdadeDestinoId.value.trim()

  if (!trimmedTitle) {
    titleError.value = 'Informe o título do aviso.'
  } else if (trimmedTitle.length > 120) {
    titleError.value = 'O título deve ter no máximo 120 caracteres.'
  }

  if (!trimmedContent) {
    contentError.value = 'Informe o conteúdo do aviso.'
  } else if (trimmedContent.length > 2000) {
    contentError.value = 'O conteúdo deve ter no máximo 2000 caracteres.'
  }

  if (escopo.value === 'POR_FACULDADE' && !trimmedCollege) {
    collegeError.value = 'Informe o ID da faculdade de destino para avisos por faculdade.'
  }

  return !titleError.value && !contentError.value && !collegeError.value
}

async function submit() {
  const dialog = currentDialog.value
  if (!dialog) return
  if (store.submitting || store.archivingId !== null) return

  operationError.value = ''

  if (dialog.kind === 'create') {
    if (!validateCreateForm()) {
      await nextTick()
      if (titleError.value) document.getElementById(tituloId)?.focus()
      else if (contentError.value) document.getElementById(conteudoId)?.focus()
      else if (collegeError.value) document.getElementById(faculdadeId)?.focus()
      return
    }

    try {
      await store.publish({
        titulo: titulo.value.trim(),
        conteudo: conteudo.value.trim(),
        escopo: escopo.value,
        faculdadeDestinoId: escopo.value === 'POR_FACULDADE' ? faculdadeDestinoId.value.trim() : null,
      })
      feedback.value = 'Aviso publicado com sucesso.'
      currentDialog.value = undefined
    } catch {
      operationError.value = store.errorMessage ?? 'Não foi possível publicar o aviso.'
    }
    return
  }

  try {
    await store.archive(dialog.announcement.id)
    feedback.value = 'Aviso arquivado com sucesso.'
    currentDialog.value = undefined
  } catch {
    operationError.value = store.errorMessage ?? 'Não foi possível arquivar o aviso.'
  }
}

function formatDateTime(value: string | null) {
  if (!value) return '—'
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return value
  return date.toLocaleString('pt-BR')
}

onMounted(() => {
  void store.load(includeArchivedModel.value)
})
</script>

<template>
  <div class="space-y-6">
    <div class="flex flex-wrap items-start justify-between gap-4">
      <p class="max-w-prose text-body text-muted">
        Publique avisos gerais ou direcionados por faculdade e arquive comunicados encerrados.
      </p>
      <BaseButton :disabled="store.listState !== 'ready'" @click="openCreateDialog($event)">
        Novo aviso
      </BaseButton>
    </div>

    <BaseAlert v-if="feedback" variant="success">{{ feedback }}</BaseAlert>

    <BaseCard>
      <div class="grid gap-4 sm:grid-cols-[minmax(0,2fr)_auto] sm:items-end">
        <BaseInput
          :id="searchId"
          v-model="search"
          type="search"
          label="Pesquisar por título, conteúdo ou faculdade"
        />
        <label class="flex cursor-pointer items-center gap-2 text-sm font-medium">
          <input
            v-model="includeArchivedModel"
            type="checkbox"
            class="h-4 w-4 rounded border-border"
            @change="onIncludeArchivedChange"
          />
          <span>Incluir arquivados</span>
        </label>
      </div>
    </BaseCard>

    <p v-if="store.listState === 'loading'" class="text-body text-muted" role="status">
      Carregando avisos administrativos…
    </p>

    <div v-else-if="store.listState === 'error'" class="space-y-4">
      <BaseAlert variant="danger">
        {{ store.errorMessage ?? 'Não foi possível carregar os avisos administrativos.' }}
      </BaseAlert>
      <BaseButton :id="retryId" variant="secondary" @click="reloadFromAction()">
        Tentar novamente
      </BaseButton>
    </div>

    <BaseCard v-else-if="!store.items.length">
      <p role="status">Nenhum aviso administrativo encontrado.</p>
    </BaseCard>

    <BaseCard v-else-if="!visibleAnnouncements.length">
      <p role="status">Nenhum aviso corresponde à pesquisa informada.</p>
      <BaseButton class="mt-3" variant="secondary" @click="search = ''">
        Limpar pesquisa
      </BaseButton>
    </BaseCard>

    <ul v-else aria-label="Avisos administrativos" class="grid gap-4 lg:grid-cols-2">
      <li v-for="item in visibleAnnouncements" :key="item.id" class="min-w-0">
        <BaseCard class="flex h-full flex-col justify-between gap-4">
          <div class="space-y-3">
            <div class="flex flex-wrap items-start justify-between gap-2">
              <h2 class="break-words text-lg font-semibold">{{ item.titulo }}</h2>
              <div class="flex flex-wrap gap-2">
                <BaseBadge :variant="item.escopo === 'GERAL' ? 'info' : 'neutral'">
                  {{ item.escopo === 'GERAL' ? 'Geral' : 'Por faculdade' }}
                </BaseBadge>
                <BaseBadge :variant="item.arquivado ? 'neutral' : 'success'">
                  {{ item.arquivado ? 'Arquivado' : 'Ativo' }}
                </BaseBadge>
              </div>
            </div>

            <p class="whitespace-pre-line break-words text-body">{{ item.conteudo }}</p>

            <dl class="flex flex-wrap gap-x-8 gap-y-2 text-sm">
              <div v-if="item.escopo === 'POR_FACULDADE'" class="min-w-0">
                <dt class="text-muted">Faculdade destino</dt>
                <dd class="break-words">{{ item.faculdadeDestinoNome || item.faculdadeDestinoId || 'Não informada' }}</dd>
              </div>
              <div class="min-w-0">
                <dt class="text-muted">Publicado em</dt>
                <dd>{{ formatDateTime(item.dataHoraPublicacao) }}</dd>
              </div>
              <div class="min-w-0">
                <dt class="text-muted">Responsável</dt>
                <dd class="break-words">{{ item.administradorResponsavelNome }}</dd>
              </div>
              <div v-if="item.arquivado" class="min-w-0">
                <dt class="text-muted">Arquivado em</dt>
                <dd>{{ formatDateTime(item.dataHoraArquivamento) }}</dd>
              </div>
            </dl>
          </div>

          <div v-if="!item.arquivado" class="flex flex-wrap justify-end gap-2">
            <BaseButton
              variant="secondary"
              size="sm"
              :loading="store.archivingId === item.id"
              :aria-label="`Arquivar ${item.titulo}`"
              @click="openArchiveDialog(item, $event)"
            >
              Arquivar
            </BaseButton>
          </div>
        </BaseCard>
      </li>
    </ul>

    <BaseModal
      :model-value="!!currentDialog"
      :title="currentDialog?.kind === 'archive' ? 'Arquivar aviso' : 'Novo aviso'"
      :focus-fallback="searchControl"
      @update:model-value="closeDialog"
    >
      <form v-if="currentDialog" class="space-y-4" novalidate @submit.prevent="submit">
        <template v-if="currentDialog.kind === 'archive'">
          <p class="break-words">
            Arquivar o aviso <strong>{{ currentDialog.announcement.titulo }}</strong>?
            Ele deixará de aparecer na listagem ativa para os alunos.
          </p>
        </template>

        <template v-else>
          <BaseInput
            :id="tituloId"
            v-model="titulo"
            label="Título"
            required
            :error="titleError"
            :disabled="store.submitting"
          />

          <div class="space-y-1">
            <label :for="conteudoId" class="block text-sm font-medium">
              Conteúdo <span class="text-danger">*</span>
            </label>
            <textarea
              :id="conteudoId"
              v-model="conteudo"
              rows="4"
              required
              :disabled="store.submitting"
              class="w-full rounded-md border border-border bg-surface px-3 py-2 text-body"
            />
            <p v-if="contentError" class="text-sm text-danger">{{ contentError }}</p>
          </div>

          <BaseSelect
            v-model="escopo"
            label="Escopo"
            :options="scopeOptions"
            :disabled="store.submitting"
          />

          <BaseInput
            v-if="escopo === 'POR_FACULDADE'"
            :id="faculdadeId"
            v-model="faculdadeDestinoId"
            label="ID da faculdade de destino"
            required
            :error="collegeError"
            :disabled="store.submitting"
          />
        </template>

        <BaseAlert v-if="operationError" variant="danger">{{ operationError }}</BaseAlert>

        <div class="flex flex-wrap justify-end gap-2">
          <BaseButton
            variant="secondary"
            :disabled="store.submitting || store.archivingId !== null"
            @click="closeDialog"
          >
            Cancelar
          </BaseButton>
          <BaseButton
            type="submit"
            :loading="store.submitting || store.archivingId !== null"
          >
            {{ currentDialog.kind === 'archive' ? 'Confirmar arquivamento' : 'Publicar aviso' }}
          </BaseButton>
        </div>
      </form>
    </BaseModal>
  </div>
</template>
