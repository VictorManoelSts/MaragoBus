interface FieldError {
  campo: string
  mensagem: string
}

interface HttpErrorMetadata {
  code?: string
  apiMessage?: string
  detail?: string
  correlationId?: string
  fieldErrors?: FieldError[]
  retryAfterSeconds?: number
}

const messages: Readonly<Partial<Record<number, string>>> = {
  400: 'Confira os dados informados e tente novamente.',
  401: 'Sessão expirada. Entre novamente.',
  403: 'Você não tem permissão para realizar esta operação.',
  404: 'O recurso solicitado não foi encontrado.',
  409: 'Ocorreu um conflito. Atualize os dados e tente novamente.',
  422: 'A operação não pôde ser concluída. Confira os dados informados.',
}
const unexpectedMessage = 'Não foi possível concluir a operação. Tente novamente.'
const httpDateFormats = [
  /^[A-Z][a-z]{2}, \d{2} [A-Z][a-z]{2} \d{4} \d{2}:\d{2}:\d{2} GMT$/,
  /^[A-Z][a-z]+, \d{2}-[A-Z][a-z]{2}-\d{2} \d{2}:\d{2}:\d{2} GMT$/,
  /^[A-Z][a-z]{2} [A-Z][a-z]{2} (?: \d|\d{2}) \d{2}:\d{2}:\d{2} \d{4}$/,
]
const technicalText = /\b(?:\w*(?:Exception|Error)|SQLSTATE|stack\s*trace|SELECT\s+.+\s+FROM|INSERT\s+INTO|UPDATE\s+.+\s+SET|DELETE\s+FROM)\b/i
const sensitiveText = /\b(?:Bearer\s+\S+|\d{3}\.?\d{3}\.?\d{3}-?\d{2})\b|\b[^\s@]+@[^\s@]+\.[^\s@]+\b|(?:senha|password|token|secret|authorization)\s*[:=]/i

export class HttpError extends Error {
  readonly code?: string
  readonly apiMessage?: string
  readonly detail?: string
  readonly correlationId?: string
  readonly fieldErrors: readonly FieldError[]
  readonly retryAfterSeconds?: number

  constructor(readonly status: number, message: string, metadata: HttpErrorMetadata = {}) {
    super(message)
    this.name = 'HttpError'
    this.code = metadata.code
    this.apiMessage = metadata.apiMessage
    this.detail = metadata.detail
    this.correlationId = metadata.correlationId
    this.fieldErrors = metadata.fieldErrors ?? []
    this.retryAfterSeconds = metadata.retryAfterSeconds
  }
}

function asRecord(value: unknown): Record<string, unknown> | undefined {
  return typeof value === 'object' && value !== null && !Array.isArray(value)
    ? value as Record<string, unknown> : undefined
}

function nonEmptyText(value: unknown) {
  return typeof value === 'string' && value.trim() ? value : undefined
}

function parseFieldErrors(value: unknown): FieldError[] {
  if (!Array.isArray(value)) return []
  return value.flatMap((item: unknown) => {
    const entry = asRecord(item)
    const campo = nonEmptyText(entry?.campo)
    const mensagem = nonEmptyText(entry?.mensagem)
    return campo && mensagem ? [{ campo, mensagem }] : []
  })
}

function parseRetryAfter(header: string | null | undefined, now: number) {
  const value = header?.trim()
  if (!value) return undefined
  if (/^[0-9]+$/.test(value)) {
    const seconds = Number(value)
    return Number.isSafeInteger(seconds) ? seconds : undefined
  }
  // Date.parse also accepts non-HTTP values such as "-1" and "1.5".
  const format = httpDateFormats.findIndex(pattern => pattern.test(value))
  if (format === -1) return undefined
  const date = new Date(format === 2 ? `${value} GMT` : value)
  if (!Number.isFinite(date.getTime()) || (format === 0 && date.toUTCString() !== value)) return undefined
  return Math.max(0, Math.ceil((date.getTime() - now) / 1000))
}

function publicMessage(status: number, retryAfterSeconds?: number, apiMessage?: string) {
  if (status === 429) {
    const seconds = retryAfterSeconds
    if (seconds === undefined) return 'Muitas solicitações. Aguarde um pouco e tente novamente.'
    if (seconds === 0) return 'Muitas solicitações. Tente novamente.'
    return `Muitas solicitações. Tente novamente em ${seconds} ${seconds === 1 ? 'segundo' : 'segundos'}.`
  }
  if (status >= 500) return 'O serviço está indisponível. Tente novamente mais tarde.'
  const message = apiMessage?.trim()
  // Only validation and domain responses are expected to contain user-facing text.
  if ([400, 409, 422].includes(status) && message && message.length <= 300
      && !/[<>\p{Cc}]|https?:\/\//iu.test(message)
      && !technicalText.test(message) && !sensitiveText.test(message)) {
    return message
  }
  return messages[status] ?? unexpectedMessage
}

export function connectionError(ErrorType = HttpError) {
  return new ErrorType(0, 'Não foi possível estabelecer conexão com a API. Tente novamente.')
}

export async function readHttpError(
  response: Response,
  { ErrorType = HttpError, now = Date.now(), unauthorizedMessage }: {
    ErrorType?: typeof HttpError
    now?: number
    unauthorizedMessage?: string
  } = {},
): Promise<HttpError> {
  const status = response.status
  const body = asRecord(await response.json().catch(() => undefined) as unknown)
  const detail = nonEmptyText(body?.detail)
  const apiMessage = nonEmptyText(body?.mensagem) ?? detail
  const metadata: HttpErrorMetadata = {
    code: nonEmptyText(body?.codigo),
    apiMessage: apiMessage ?? nonEmptyText(body?.title),
    detail,
    correlationId: nonEmptyText(body?.correlationId) ?? nonEmptyText(response.headers?.get('X-Correlation-Id')),
    fieldErrors: parseFieldErrors(body?.detalhes),
    retryAfterSeconds: status === 429 ? parseRetryAfter(response.headers?.get('Retry-After'), now) : undefined,
  }
  const message = (status === 401 && unauthorizedMessage) || publicMessage(status, metadata.retryAfterSeconds, apiMessage)
  return new ErrorType(status, message, metadata)
}

export async function readApiJson<T>(response: Response, ErrorType = HttpError): Promise<T> {
  if (!response.ok) throw await readHttpError(response, { ErrorType })
  try {
    return await response.json() as T
  } catch {
    throw new HttpError(502, 'O serviço retornou uma resposta inválida. Tente novamente.')
  }
}

export function httpErrorMessage(error: unknown, fallback = unexpectedMessage) {
  return error instanceof HttpError ? error.message : fallback
}
