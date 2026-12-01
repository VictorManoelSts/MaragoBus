import type { InjectionKey } from 'vue'
import { createAvisosClient, type AvisosClient } from '@maragobus/shared'
import { useSessionStore } from '@maragobus/shared/auth/session'
import { apiBaseUrl } from './index'

export const portalAvisosServiceKey: InjectionKey<AvisosClient> = Symbol('portalAvisosService')

export function createPortalAvisosClient(): AvisosClient {
  const session = useSessionStore()
  return createAvisosClient({
    fetchFn: (input, init) => session.request(String(input), init),
    baseUrl: apiBaseUrl ?? '',
  })
}

