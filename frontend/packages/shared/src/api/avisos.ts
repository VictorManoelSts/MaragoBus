import type {
  AvisoAdministrativoResponse,
  AvisoAlunoResponse,
  CriacaoAvisoAdministrativoRequest,
  PagedResponse,
  ProblemDetailsError,
} from '../types/announcements'

export class AvisosApiError extends Error {
  readonly status: number
  readonly detail?: string

  constructor(status: number, message: string, detail?: string) {
    super(message)
    this.name = 'AvisosApiError'
    this.status = status
    this.detail = detail
  }
}

export interface AvisosHttpClientOptions {
  baseUrl?: string
  fetchFn?: typeof fetch
  getHeaders?: () => Record<string, string> | Promise<Record<string, string>>
}

function normalizeBaseUrl(baseUrl?: string): string {
  if (!baseUrl) return ''
  return baseUrl.replace(/\/+$/, '').replace(/\/api$/, '')
}

function buildQuery(params: Record<string, string | number | boolean | undefined | null>): string {
  const search = new URLSearchParams()
  for (const [key, value] of Object.entries(params)) {
    if (value !== undefined && value !== null) {
      search.set(key, String(value))
    }
  }
  const query = search.toString()
  return query ? `?${query}` : ''
}

export function createAvisosClient(options: AvisosHttpClientOptions = {}) {
  const baseUrl = normalizeBaseUrl(options.baseUrl ?? (import.meta.env.VITE_API_BASE_URL as string | undefined))
  const fetchFn = options.fetchFn ?? fetch

  async function request<T>(path: string, init: RequestInit = {}): Promise<T> {
    const extraHeaders = options.getHeaders ? await options.getHeaders() : {}
    const headers: Record<string, string> = {
      Accept: 'application/json',
      ...extraHeaders,
      ...(init.headers as Record<string, string> | undefined),
    }

    if (init.body !== undefined && !headers['Content-Type']) {
      headers['Content-Type'] = 'application/json'
    }

    const response = await fetchFn(`${baseUrl}${path}`, {
      ...init,
      headers,
      credentials: init.credentials ?? 'include',
    })

    if (!response.ok) {
      let problem: ProblemDetailsError | undefined
      try {
        problem = (await response.json()) as ProblemDetailsError
      } catch {
        problem = undefined
      }
      const message = problem?.detail || problem?.title || `Erro HTTP ${response.status} ao acessar ${path}.`
      throw new AvisosApiError(response.status, message, problem?.detail)
    }

    return (await response.json()) as T
  }

  return {
    publicar(payload: CriacaoAvisoAdministrativoRequest): Promise<AvisoAdministrativoResponse> {
      return request<AvisoAdministrativoResponse>('/api/avisos', {
        method: 'POST',
        body: JSON.stringify(payload),
      })
    },

    listarParaAdministracao(params: {
      incluirArquivados?: boolean
      page?: number
      size?: number
    } = {}): Promise<PagedResponse<AvisoAdministrativoResponse>> {
      const query = buildQuery({
        incluirArquivados: params.incluirArquivados ?? false,
        page: params.page ?? 0,
        size: params.size,
      })
      return request<PagedResponse<AvisoAdministrativoResponse>>(`/api/avisos${query}`, {
        method: 'GET',
      })
    },

    arquivar(id: string): Promise<AvisoAdministrativoResponse> {
      return request<AvisoAdministrativoResponse>(`/api/avisos/${encodeURIComponent(id)}/arquivar`, {
        method: 'POST',
      })
    },

    listarParaAluno(params: {
      page?: number
      size?: number
    } = {}): Promise<PagedResponse<AvisoAlunoResponse>> {
      const query = buildQuery({
        page: params.page ?? 0,
        size: params.size,
      })
      return request<PagedResponse<AvisoAlunoResponse>>(`/api/avisos/aluno${query}`, {
        method: 'GET',
      })
    },

    marcarComoLido(id: string): Promise<AvisoAlunoResponse> {
      return request<AvisoAlunoResponse>(`/api/avisos/${encodeURIComponent(id)}/leitura`, {
        method: 'POST',
      })
    },
  }
}

export type AvisosClient = ReturnType<typeof createAvisosClient>
