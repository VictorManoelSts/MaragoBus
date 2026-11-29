import type { InjectionKey } from 'vue'
import { createAvisosClient, type AvisosClient } from '@maragobus/shared'
import { apiBaseUrl } from './index'

export const portalAvisosServiceKey: InjectionKey<AvisosClient> = Symbol('portalAvisosService')

export function createPortalAvisosClient(): AvisosClient {
  return createAvisosClient({
    baseUrl: apiBaseUrl ?? '',
  })
}

