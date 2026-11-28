export type EscopoAviso = 'GERAL' | 'POR_FACULDADE'

export interface CriacaoAvisoAdministrativoRequest {
  titulo: string
  conteudo: string
  escopo: EscopoAviso
  faculdadeDestinoId: string | null
}

export interface AvisoAdministrativoResponse {
  id: string
  titulo: string
  conteudo: string
  escopo: EscopoAviso
  faculdadeDestinoId: string | null
  faculdadeDestinoNome: string | null
  administradorResponsavelId: string
  administradorResponsavelNome: string
  dataHoraPublicacao: string
  arquivado: boolean
  dataHoraArquivamento: string | null
  arquivadoPorId: string | null
  arquivadoPorNome: string | null
}

export interface AvisoAlunoResponse {
  id: string
  titulo: string
  conteudo: string
  escopo: EscopoAviso
  faculdadeDestinoId: string | null
  faculdadeDestinoNome: string | null
  dataHoraPublicacao: string
  lido: boolean
  dataHoraLeitura: string | null
}

export interface PageMetadata {
  size: number
  number: number
  totalElements: number
  totalPages: number
}

export interface PagedResponse<T> {
  content: T[]
  page?: PageMetadata
  size?: number
  number?: number
  totalElements?: number
  totalPages?: number
}

export interface ProblemDetailsError {
  title?: string
  status?: number
  detail?: string
}
