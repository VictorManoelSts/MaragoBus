<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { CalendarDays, GraduationCap, MapPin } from '@lucide/vue'
import { RouterLink, useRouter } from 'vue-router'
import { BaseAlert, BaseBadge, BaseButton, BaseCard, BaseModal, BrandLogo } from '@maragobus/shared'
import { useSessionStore } from '@maragobus/shared/auth/session'
import { useStudentApiReservations, type StudentReservation, type StudentReservationView } from '../stores/student-api-reservations'
import { useTransportClock } from '../composables/useTransportClock'
import { formatCivilDate } from '../utils/format-transport-date'
import { getCancellationDeadline, getTransportDate } from '../utils/reservation-availability'

const props = defineProps<{ view: StudentReservationView }>()
const store = useStudentApiReservations()
const session = useSessionStore()
const router = useRouter()
const { reference } = useTransportClock(false)
const today = computed(() => getTransportDate(reference.value))
const filter = ref('all')
const selected = ref<StudentReservation | null>(null)
const feedback = ref('')
const academic = computed(() => store.profile?.perfilAluno)
const current = computed(() => store.panel?.reservaAtual)
const upcoming = computed(() => store.panel?.proximaReserva)
const titles: Record<StudentReservationView, string> = {
  home: 'Painel do aluno', history: 'Minhas reservas', receipt: 'Comprovante', profile: 'Meu perfil',
}
const filters = [
  { value: 'all', label: 'Todas' },
  { value: 'confirmed', label: 'Confirmadas' },
  { value: 'cancelled', label: 'Canceladas' },
]
const records = computed(() => store.history.filter(item => filter.value === 'all'
  || (filter.value === 'confirmed' ? confirmed(item) : cancelled(item))))
const loading = computed(() => {
  if (props.view === 'history') return store.loading.history
  if (props.view === 'profile') return store.loading.profile
  return store.loading.panel || (props.view === 'home' && store.loading.profile)
})
const error = computed(() => {
  if (props.view === 'history') return store.errors.history
  if (props.view === 'profile') return store.errors.profile
  return store.errors.panel || (props.view === 'home' ? store.errors.profile : '')
})

watch(() => [props.view, session.user?.id, today.value] as const, () => {
  feedback.value = ''
  store.actionError = ''
  selected.value = null
  void store.load(props.view)
}, { immediate: true })

function confirmed(item: { statusReserva: string }) {
  return item.statusReserva === 'CONFIRMADA'
}

const cancellationStatuses = new Set([
  'CANCELADA_PELO_ALUNO', 'CANCELADA_POR_SUSPENSAO', 'CANCELADA_SEM_FUNCIONAMENTO',
  'CANCELADA_POR_PONTO_INATIVO', 'CANCELADA_POR_DESATIVACAO',
])

function cancelled(item: { statusReserva: string }) {
  return cancellationStatuses.has(item.statusReserva)
}

function badge(item: { statusReserva: string }) {
  if (confirmed(item)) return { variant: 'success', label: 'Confirmada' } as const
  if (cancelled(item)) return { variant: 'danger', label: 'Cancelada' } as const
  return { variant: 'neutral', label: 'Situação indisponível' } as const
}

function canCancel(item: StudentReservation) {
  return confirmed(item) && reference.value < getCancellationDeadline(item.dataUtilizacao)
}

async function createReservation() {
  feedback.value = ''
  if (await store.create()) feedback.value = 'Reserva confirmada.'
}

async function cancelReservation() {
  if (!selected.value) return
  feedback.value = ''
  if (await store.cancel(selected.value.id)) feedback.value = 'Reserva cancelada.'
  selected.value = null
}

async function logout() {
  await session.logout().catch(() => {})
  await router.replace('/login')
}
</script>

<template>
  <div class="min-w-0 space-y-4" :class="{ 'mx-auto max-w-md': view === 'receipt' }">
    <header class="space-y-1" :class="{ 'text-center': view === 'receipt' }">
      <BrandLogo v-if="view === 'receipt'" class="mx-auto w-36" />
      <h1 class="text-page">{{ view === 'home' && session.user ? 'Olá, ' + session.user.name.split(' ')[0] + '!' : titles[view] }}</h1>
      <p v-if="view === 'home'" class="text-body text-muted">Acompanhe e gerencie suas reservas de transporte.</p>
    </header>

    <p v-if="loading" role="status" class="text-helper text-muted">Carregando…</p>
    <BaseAlert v-else-if="error" variant="danger">
      <p>{{ error }}</p>
      <BaseButton class="mt-2" size="sm" variant="outline" @click="store.load(view)">Tentar novamente</BaseButton>
    </BaseAlert>
    <BaseAlert v-if="store.actionError && (view === 'home' || view === 'history')" variant="warning">
      {{ store.actionError }}
    </BaseAlert>
    <BaseAlert v-if="feedback" variant="success">{{ feedback }}</BaseAlert>

    <template v-if="!loading && !error && (view === 'home' || view === 'receipt')">
      <BaseCard v-if="current && (view === 'home' || confirmed(current))">
        <div class="flex flex-wrap items-center justify-between gap-2">
          <h2 class="text-subtitle">{{ view === 'receipt' ? 'Dados da viagem' : 'Sua reserva atual' }}</h2>
          <BaseBadge :variant="badge(current).variant">{{ badge(current).label }}</BaseBadge>
        </div>
        <dl class="mt-3 grid gap-3 text-helper" :class="{ 'sm:grid-cols-3': view === 'home' }">
          <div class="flex items-start gap-2">
            <CalendarDays :size="18" class="shrink-0 text-identity" aria-hidden="true" />
            <div><dt class="text-muted">Data da viagem</dt><dd><time :datetime="current.dataUtilizacao">{{ formatCivilDate(current.dataUtilizacao) }}</time></dd></div>
          </div>
          <div v-if="current.faculdadeNome" class="flex items-start gap-2">
            <GraduationCap :size="18" class="shrink-0 text-identity" aria-hidden="true" />
            <div><dt class="text-muted">Faculdade</dt><dd>{{ current.faculdadeNome }}</dd></div>
          </div>
          <div v-if="current.pontoEmbarqueNome" class="flex items-start gap-2">
            <MapPin :size="18" class="shrink-0 text-identity" aria-hidden="true" />
            <div><dt class="text-muted">Ponto de embarque</dt><dd>{{ current.pontoEmbarqueNome }}</dd></div>
          </div>
          <div v-if="view === 'receipt' && session.user">
            <dt class="text-muted">Aluno</dt><dd>{{ session.user.name }}</dd>
          </div>
        </dl>
        <RouterLink v-if="view === 'home' && confirmed(current)" :to="{ name: 'receipt' }" class="mb-button mb-button--primary mb-button--sm mt-3">
          Ver comprovante
        </RouterLink>
      </BaseCard>
      <BaseAlert v-else-if="view === 'home' && store.panel" variant="info">Nenhuma reserva atual informada pelo servidor.</BaseAlert>
      <BaseAlert v-else-if="current && cancelled(current)" variant="info">Reserva atual cancelada. Comprovante indisponível.</BaseAlert>
      <BaseAlert v-else-if="current" variant="info">Situação da reserva atual indisponível.</BaseAlert>
      <BaseCard v-if="upcoming && (view === 'home' || (!current && confirmed(upcoming)))">
        <div class="flex flex-wrap items-center justify-between gap-2">
          <h2 class="text-subtitle">Próxima reserva</h2>
          <BaseBadge :variant="badge(upcoming).variant">{{ badge(upcoming).label }}</BaseBadge>
        </div>
        <p class="mt-2 text-helper">
          <time :datetime="upcoming.dataUtilizacao">{{ formatCivilDate(upcoming.dataUtilizacao) }}</time>
        </p>
        <p v-if="confirmed(upcoming)" class="mt-1 text-helper text-muted">Comprovante disponível no dia da viagem.</p>
      </BaseCard>
      <BaseAlert v-if="view === 'receipt' && store.panel && !current && (!upcoming || !confirmed(upcoming))" variant="info">
        Não há reserva atual ou próxima confirmada.
      </BaseAlert>
      <BaseCard v-if="view === 'home'">
        <h2 class="text-subtitle">Fazer reserva</h2>
        <p v-if="academic?.pontoEmbarquePadraoId" class="my-2 text-helper">
          Ponto de embarque padrão<span v-if="academic.pontoEmbarquePadraoNome">: {{ academic.pontoEmbarquePadraoNome }}</span>
        </p>
        <p v-else class="my-2 text-helper text-muted">Seu perfil não tem ponto de embarque padrão.</p>
        <div class="flex flex-wrap gap-2">
          <BaseButton :disabled="!academic?.pontoEmbarquePadraoId || store.action !== null" :loading="store.action === 'create'" @click="createReservation">
            Confirmar reserva
          </BaseButton>
          <RouterLink :to="{ name: 'reservations' }" class="mb-button mb-button--outline">Minhas reservas</RouterLink>
        </div>
      </BaseCard>
    </template>

    <template v-if="view === 'history'">
      <fieldset class="grid w-full max-w-sm grid-cols-3 gap-2 rounded-control border border-line p-2">
        <legend class="sr-only">Filtrar reservas desta página por situação</legend>
        <label v-for="option in filters" :key="option.value" class="flex items-center gap-1 text-helper">
          <input v-model="filter" type="radio" name="reservation-status" :value="option.value"> {{ option.label }}
        </label>
      </fieldset>
      <template v-if="!loading && !error">
        <BaseCard v-if="!records.length">Nenhuma reserva nesta página com o filtro selecionado.</BaseCard>
        <BaseCard v-for="item in records" :key="item.id">
          <div class="flex flex-wrap items-center justify-between gap-2">
            <h2 class="text-subtitle"><time :datetime="item.dataUtilizacao">{{ formatCivilDate(item.dataUtilizacao) }}</time></h2>
            <BaseBadge :variant="badge(item).variant">{{ badge(item).label }}</BaseBadge>
          </div>
          <p v-if="item.faculdadeNome" class="mt-2 text-helper">{{ item.faculdadeNome }}</p>
          <p v-if="item.pontoEmbarqueNome" class="text-helper text-muted">{{ item.pontoEmbarqueNome }}</p>
          <div class="mt-2 flex flex-wrap gap-2">
            <BaseButton v-if="canCancel(item)" size="sm" variant="outline" :disabled="store.action !== null" @click="selected = item">
              Cancelar reserva
            </BaseButton>
            <RouterLink v-if="item.dataUtilizacao === today && confirmed(item)" :to="{ name: 'receipt' }" class="mb-button mb-button--outline mb-button--sm">
              Ver comprovante
            </RouterLink>
          </div>
        </BaseCard>
        <nav v-if="store.page.totalPages > 1" aria-label="Páginas do histórico" class="flex flex-wrap items-center gap-2">
          <BaseButton size="sm" variant="outline" :disabled="store.page.number === 0 || store.action !== null" @click="store.loadHistory(store.page.number - 1)">Anterior</BaseButton>
          <span class="text-helper">Página {{ store.page.number + 1 }} de {{ store.page.totalPages }}</span>
          <BaseButton size="sm" variant="outline" :disabled="store.page.number + 1 >= store.page.totalPages || store.action !== null" @click="store.loadHistory(store.page.number + 1)">Próxima</BaseButton>
        </nav>
      </template>
      <BaseModal :model-value="selected !== null" title="Cancelar reserva" @update:model-value="selected = null">
        <p v-if="selected">Confirma o cancelamento da viagem de {{ formatCivilDate(selected.dataUtilizacao) }}?</p>
        <template #footer>
          <BaseButton variant="outline" @click="selected = null">Voltar</BaseButton>
          <BaseButton :loading="store.action === 'cancel'" :disabled="store.action !== null" @click="cancelReservation">Confirmar cancelamento</BaseButton>
        </template>
      </BaseModal>
    </template>

    <template v-if="view === 'profile'">
      <BaseCard v-if="store.profile && !loading && !error">
        <h2 class="text-subtitle">Dados pessoais e acadêmicos</h2>
        <dl class="mt-3 grid gap-3 text-helper sm:grid-cols-2">
          <div><dt class="text-muted">Nome</dt><dd>{{ store.profile.nome }}</dd></div>
          <div><dt class="text-muted">E-mail</dt><dd>{{ store.profile.email }}</dd></div>
          <div><dt class="text-muted">Telefone</dt><dd>{{ store.profile.telefone }}</dd></div>
          <div v-if="academic?.faculdadeNome"><dt class="text-muted">Faculdade</dt><dd>{{ academic.faculdadeNome }}</dd></div>
          <div v-if="academic?.cursoNome"><dt class="text-muted">Curso</dt><dd>{{ academic.cursoNome }}</dd></div>
          <div v-if="academic?.pontoEmbarquePadraoNome"><dt class="text-muted">Ponto de embarque padrão</dt><dd>{{ academic.pontoEmbarquePadraoNome }}</dd></div>
        </dl>
      </BaseCard>
      <BaseButton variant="outline" @click="logout">Sair</BaseButton>
    </template>
  </div>
</template>
