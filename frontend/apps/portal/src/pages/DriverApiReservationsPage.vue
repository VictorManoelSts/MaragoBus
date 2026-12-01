<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { Building2, ChevronDown, ChevronRight, UserRound } from '@lucide/vue'
import { BaseAlert, BaseButton, BaseCard, BaseInput, BaseModal, BaseSelect } from '@maragobus/shared'
import { useDriverApiReservations, type ConfirmedPassenger } from '../stores/driver-api-reservations'
import { getTransportDate } from '../utils/reservation-availability'
import { formatCivilDate } from '../utils/format-transport-date'

const store = useDriverApiReservations()
const date = ref(getTransportDate(new Date()))
const facultyId = ref('all')
const pointId = ref('all')
const passenger = ref<ConfirmedPassenger | null>(null)
const heading = ref<HTMLHeadingElement>()
const faculties = computed(() => store.summary?.faculdades ?? [])
const facultyOptions = computed(() => [
  { label: 'Todas as faculdades', value: 'all' },
  ...faculties.value.flatMap(faculty => faculty.faculdadeId
    ? [{ label: faculty.faculdadeNome ?? 'Faculdade sem nome', value: faculty.faculdadeId }] : []),
])
const pointOptions = computed(() => {
  const options = new Map<string, string>()
  for (const faculty of faculties.value) {
    if (facultyId.value !== 'all' && faculty.faculdadeId !== facultyId.value) continue
    for (const point of faculty.pontosEmbarque) {
      if (point.pontoEmbarqueId) options.set(point.pontoEmbarqueId, point.pontoEmbarqueNome ?? 'Ponto sem nome')
    }
  }
  return [{ label: 'Todos os pontos', value: 'all' },
    ...Array.from(options, ([value, label]) => ({ value, label }))]
})

function filters(page = 0) {
  return { page, facultyId: facultyId.value === 'all' ? undefined : facultyId.value,
    pointId: pointId.value === 'all' ? undefined : pointId.value }
}

function refresh() {
  passenger.value = null
  return store.load(date.value, filters())
}

watch([date, () => store.owner], () => {
  facultyId.value = pointId.value = 'all'
  void refresh()
}, { immediate: true })

function showPage(page: number) {
  passenger.value = null
  void store.loadPassengers(date.value, filters(page))
}

function selectFaculty(value: string) {
  facultyId.value = value
  pointId.value = 'all'
  showPage(0)
}

function selectPoint(value: string) {
  pointId.value = value
  showPage(0)
}
</script>

<template>
  <div class="min-w-0 space-y-6">
    <header class="grid min-w-0 gap-4 lg:grid-cols-[minmax(0,1fr)_12rem] lg:items-end">
      <div>
        <h1 ref="heading" tabindex="-1" class="text-page">Reservas</h1>
        <p class="mt-2 text-body text-muted">Consulte as reservas confirmadas do transporte.</p>
      </div>
      <BaseInput id="driver-reservation-date" v-model="date" type="date" label="Data da viagem" />
    </header>

    <BaseAlert v-if="!date" variant="info">Selecione a data da viagem.</BaseAlert>
    <template v-else>
      <BaseButton variant="outline" size="sm" :disabled="store.loading.summary || store.loading.passengers" @click="refresh">
        Atualizar consultas
      </BaseButton>

      <p v-if="store.loading.summary" role="status" class="text-helper text-muted">Carregando resumo…</p>
      <BaseAlert v-else-if="store.errors.summary" variant="danger">{{ store.errors.summary }}</BaseAlert>
      <template v-else-if="store.summary">
        <div class="grid grid-cols-2 gap-3 sm:gap-4">
          <BaseCard><dl>
            <dt class="text-helper text-muted">Reservas confirmadas</dt>
            <dd class="mt-1 text-page text-heading tabular-nums">{{ store.summary.totalReservas }}</dd>
          </dl></BaseCard>
          <BaseCard><dl>
            <dt class="text-helper text-muted">Faculdades</dt>
            <dd class="mt-1 text-page text-heading tabular-nums">{{ store.summary.quantidadeFaculdades }}</dd>
          </dl></BaseCard>
        </div>

        <section class="space-y-3" aria-labelledby="driver-reservations-by-college">
          <h2 id="driver-reservations-by-college" class="text-subtitle text-heading">Reservas por faculdade</h2>
          <BaseCard class="[&>.mb-card__body]:p-0">
            <ul v-if="faculties.length" class="divide-y divide-line">
              <li v-for="faculty in faculties" :key="faculty.faculdadeId ?? 'sem-faculdade'">
                <details class="group">
                  <summary class="flex cursor-pointer list-none items-center gap-3 rounded-control px-4 py-3.5 hover:bg-hover sm:px-6 [&::-webkit-details-marker]:hidden">
                    <Building2 :size="20" aria-hidden="true" class="shrink-0 text-identity" />
                    <span class="min-w-0 flex-1 wrap-anywhere">
                      <strong class="block text-body font-semibold">{{ faculty.faculdadeNome ?? 'Faculdade não informada' }}</strong>
                      <span class="text-helper text-muted">{{ faculty.totalReservas }} {{ faculty.totalReservas === 1 ? 'reserva confirmada' : 'reservas confirmadas' }}</span>
                    </span>
                    <ChevronDown :size="20" aria-hidden="true" class="shrink-0 text-identity group-open:rotate-180" />
                  </summary>
                  <ul class="mx-4 divide-y divide-line border-t border-line pb-2 sm:mx-6">
                    <li v-for="point in faculty.pontosEmbarque" :key="point.pontoEmbarqueId ?? 'sem-ponto'" class="flex justify-between gap-2 px-2 py-2 text-helper">
                      <span>{{ point.pontoEmbarqueNome ?? 'Ponto de embarque não informado' }}</span>
                      <span>{{ point.totalReservas }}</span>
                    </li>
                  </ul>
                </details>
              </li>
            </ul>
            <p v-else class="px-4 py-6 text-center text-body text-muted">Nenhuma reserva confirmada para esta data.</p>
          </BaseCard>
        </section>
      </template>

      <section class="space-y-3" aria-labelledby="driver-passenger-list">
        <h2 id="driver-passenger-list" class="text-subtitle text-heading">Passageiros confirmados</h2>
        <div class="grid gap-3 sm:grid-cols-2">
          <BaseSelect id="driver-faculty-filter" :model-value="facultyId" label="Faculdade" :options="facultyOptions"
            :disabled="store.loading.summary" @update:model-value="selectFaculty(String($event))" />
          <BaseSelect id="driver-boarding-point-filter" :model-value="pointId" label="Ponto de embarque" :options="pointOptions"
            :disabled="store.loading.summary" @update:model-value="selectPoint(String($event))" />
        </div>
        <p v-if="store.loading.passengers" role="status" class="text-helper text-muted">Carregando passageiros…</p>
        <BaseAlert v-else-if="store.errors.passengers" variant="danger">{{ store.errors.passengers }}</BaseAlert>
        <BaseCard v-else class="[&>.mb-card__body]:p-0">
          <ul v-if="store.passengers.length" class="divide-y divide-line">
            <li v-for="item in store.passengers" :key="item.reservaId">
              <button type="button" class="flex min-h-12 w-full items-center gap-3 rounded-control px-4 py-3 text-left hover:bg-hover sm:px-6"
                aria-haspopup="dialog" @click="passenger = item">
                <UserRound :size="18" aria-hidden="true" class="shrink-0 text-identity" />
                <span class="min-w-0 flex-1 wrap-anywhere">
                  <strong class="block text-body font-medium">{{ item.alunoNome }}</strong>
                  <span class="block text-helper text-muted">{{ item.faculdadeNome ?? 'Faculdade não informada' }}</span>
                  <span class="block text-helper text-muted">{{ item.pontoEmbarqueNome ?? 'Ponto de embarque não informado' }}</span>
                </span>
                <ChevronRight :size="16" aria-hidden="true" class="shrink-0 text-muted" />
              </button>
            </li>
          </ul>
          <p v-else role="status" class="px-4 py-6 text-center text-body text-muted">
            Nenhum passageiro confirmado para a data e os filtros selecionados.
          </p>
        </BaseCard>
        <nav v-if="!store.loading.passengers && !store.errors.passengers && store.page.totalPages > 1"
          aria-label="Páginas de passageiros" class="flex flex-wrap items-center gap-2">
          <BaseButton size="sm" variant="outline" :disabled="store.page.number === 0" @click="showPage(store.page.number - 1)">Anterior</BaseButton>
          <span class="text-helper">Página {{ store.page.number + 1 }} de {{ store.page.totalPages }}</span>
          <BaseButton size="sm" variant="outline" :disabled="store.page.number + 1 >= store.page.totalPages" @click="showPage(store.page.number + 1)">Próxima</BaseButton>
        </nav>
      </section>
    </template>

    <BaseModal :model-value="Boolean(passenger)" title="Dados do aluno"
      :focus-fallback="() => heading" @update:model-value="passenger = null">
      <dl v-if="passenger" class="space-y-3 wrap-anywhere">
        <div><dt class="text-helper text-muted">Nome</dt><dd>{{ passenger.alunoNome }}</dd></div>
        <div><dt class="text-helper text-muted">Data da viagem</dt><dd>{{ formatCivilDate(passenger.dataUtilizacao) }}</dd></div>
        <div v-if="passenger.faculdadeNome"><dt class="text-helper text-muted">Faculdade</dt><dd>{{ passenger.faculdadeNome }}</dd></div>
        <div v-if="passenger.pontoEmbarqueNome"><dt class="text-helper text-muted">Ponto de embarque</dt><dd>{{ passenger.pontoEmbarqueNome }}</dd></div>
      </dl>
    </BaseModal>
  </div>
</template>
