import { useSessionStore } from '@maragobus/shared/auth/session'
import { defineStore } from 'pinia'
import { inject, ref } from 'vue'
import type { InjectionKey } from 'vue'
import {
  AvisosApiError,
  createAvisosClient,
  type AvisosClient,
  type AvisoAdministrativoResponse,
  type CriacaoAvisoAdministrativoRequest,
} from '@maragobus/shared'

export const avisosServiceKey: InjectionKey<AvisosClient> = Symbol('avisosService')

function extractErrorMessage(err: unknown, fallback: string): string {
  if (err instanceof AvisosApiError) {
    return err.detail || err.message || fallback
  }
  if (typeof err === 'object' && err !== null) {
    const record = err as { detail?: unknown; message?: unknown }
    if (typeof record.detail === 'string' && record.detail) return record.detail
    if (typeof record.message === 'string' && record.message) return record.message
  }
  if (err instanceof Error && err.message) {
    return err.message
  }
  return fallback
}

export const useAdminAnnouncementsStore = defineStore('admin-announcements', () => {
  const session = useSessionStore()
  const defaultClient = createAvisosClient({ fetchFn: (input, init) => session.request(String(input), init) })
  const client = inject(avisosServiceKey, defaultClient)

  const items = ref<AvisoAdministrativoResponse[]>([])
  const listState = ref<'loading' | 'ready' | 'error'>('loading')
  const errorMessage = ref<string | null>(null)
  const includeArchived = ref(false)
  const submitting = ref(false)
  const archivingId = ref<string | null>(null)

  async function load(incluirArquivados = includeArchived.value) {
    includeArchived.value = incluirArquivados
    listState.value = 'loading'
    errorMessage.value = null
    try {
      const page = await client.listarParaAdministracao({
        incluirArquivados,
        page: 0,
        size: 50,
      })
      items.value = page.content ?? []
      listState.value = 'ready'
    } catch (err) {
      errorMessage.value = extractErrorMessage(err, 'Não foi possível carregar os avisos administrativos.')
      listState.value = 'error'
    }
  }

  function applyItem(updated: AvisoAdministrativoResponse) {
    const index = items.value.findIndex(item => item.id === updated.id)
    if (index === -1) {
      items.value.unshift(updated)
    } else {
      items.value[index] = updated
    }
  }

  async function publish(payload: CriacaoAvisoAdministrativoRequest) {
    submitting.value = true
    errorMessage.value = null
    try {
      const created = await client.publicar(payload)
      if (!created.arquivado || includeArchived.value) {
        applyItem(created)
      }
      return created
    } catch (err) {
      errorMessage.value = extractErrorMessage(err, 'Não foi possível publicar o aviso.')
      throw err
    } finally {
      submitting.value = false
    }
  }

  async function archive(id: string) {
    archivingId.value = id
    errorMessage.value = null
    try {
      const archived = await client.arquivar(id)
      if (includeArchived.value) {
        applyItem(archived)
      } else {
        items.value = items.value.filter(item => item.id !== id)
      }
      return archived
    } catch (err) {
      errorMessage.value = extractErrorMessage(err, 'Não foi possível arquivar o aviso.')
      throw err
    } finally {
      archivingId.value = archivingId.value === id ? null : archivingId.value
    }
  }

  return {
    items,
    listState,
    errorMessage,
    includeArchived,
    submitting,
    archivingId,
    load,
    publish,
    archive,
  }
})
