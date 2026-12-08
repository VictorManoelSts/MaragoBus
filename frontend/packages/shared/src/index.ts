export { default as BrandLogo } from './components/BrandLogo.vue'
export { default as BaseButton } from './components/BaseButton.vue'
export { default as BaseInput } from './components/BaseInput.vue'
export { default as BaseSelect } from './components/BaseSelect.vue'
export { default as BaseCard } from './components/BaseCard.vue'
export { default as BaseBadge } from './components/BaseBadge.vue'
export { default as BaseAlert } from './components/BaseAlert.vue'
export { default as BaseModal } from './components/BaseModal.vue'
export { default as MockSessionControls } from './components/MockSessionControls.vue'
export { default as SessionRecovery } from './components/SessionRecovery.vue'
export type { ApplicationId } from './types'
export type {
  BadgeVariant, BrandVariant, ButtonIcon, ButtonVariant, ControlSize,
  FeedbackVariant, InputType, SelectOption, SelectValue,
} from './types/design-system'

export type {
  AvisoAdministrativoResponse,
  AvisoAlunoResponse,
  CriacaoAvisoAdministrativoRequest,
  EscopoAviso,
  PageMetadata,
  PagedResponse,
  ProblemDetailsError,
} from './types/announcements'

export {
  AvisosApiError,
  createAvisosClient,
  type AvisosClient,
  type AvisosHttpClientOptions,
} from './api/avisos'
export { HttpError, httpErrorMessage, readApiJson } from './api/http-error'
