import { describe, expect, it } from 'vitest'
import { readHttpError, readApiJson } from '../src/api/http-error'

describe('erros HTTP compartilhados', () => {
  it('preserva código, mensagem, correlação e campos válidos no envelope legado', async () => {
    const response = Response.json({
      codigo: 'VALIDACAO_INVALIDA',
      mensagem: 'Um ou mais campos são inválidos.',
      correlationId: 'body-id',
      detalhes: [{ campo: 'email', mensagem: 'Informe um e-mail válido.' }, { campo: 1 }, null],
    }, { status: 400, headers: { 'X-Correlation-Id': 'header-id' } })
    expect(await readHttpError(response)).toMatchObject({
      status: 400, code: 'VALIDACAO_INVALIDA', correlationId: 'body-id',
      message: 'Um ou mais campos são inválidos.',
      fieldErrors: [{ campo: 'email', mensagem: 'Informe um e-mail válido.' }],
    })
  })

  it('preserva extensões e detalhe de ProblemDetail e usa o status HTTP', async () => {
    const response = Response.json({
      status: 500, codigo: 'RESERVA_JA_EXISTENTE', detail: 'A reserva já existe.',
      detalhes: [{ campo: 'data', mensagem: 'Escolha outra data.' }],
    }, { status: 409, headers: { 'Content-Type': 'application/problem+json', 'X-Correlation-Id': 'request-id' } })
    expect(await readHttpError(response)).toMatchObject({
      status: 409, code: 'RESERVA_JA_EXISTENTE', correlationId: 'request-id',
      apiMessage: 'A reserva já existe.', message: 'A reserva já existe.',
      fieldErrors: [{ campo: 'data', mensagem: 'Escolha outra data.' }],
    })
  })

  it.each([
    [400, 'dados'], [401, 'Sessão'], [403, 'permissão'], [404, 'encontrado'],
    [409, 'conflito'], [422, 'dados'], [500, 'indisponível'], [503, 'indisponível'],
  ])('fornece orientação para status %s com corpo malformado', async (status, text) => {
    const error = await readHttpError(new Response('<html>erro</html>', { status }))
    expect(error.message).toContain(text)
    expect(error.apiMessage).toBeUndefined()
  })

  it.each([401, 403, 404, 409, 422, 500])('evita expor detalhes técnicos ou sensíveis no status %s', async status => {
    const detail = 'SQLException: SELECT * FROM users; CPF 123.456.789-00'
    const error = await readHttpError(Response.json({ detail }, { status }))
    expect(error.apiMessage).toBe(detail)
    expect(error.message).not.toContain(detail)
  })

  it.each([
    ['60', 60], ['1', 1], ['0', 0], ['Fri, 01 Jan 2027 00:00:30 GMT', 30],
    ['Friday, 01-Jan-27 00:00:30 GMT', 30], ['Fri Jan  1 00:00:30 2027', 30],
    ['Thu, 31 Dec 2026 23:59:59 GMT', 0],
    [undefined, undefined], ['amanhã', undefined], ['-1', undefined],
    ['1.5', undefined], ['99999999999999999', undefined], ['Wed, 31 Feb 2027 00:00:30 GMT', undefined],
  ])('interpreta Retry-After %s', async (header, seconds) => {
    const error = await readHttpError(new Response(null, {
      status: 429, headers: header === undefined ? {} : { 'Retry-After': header },
    }), { now: Date.UTC(2027, 0, 1) })
    expect(error.retryAfterSeconds).toBe(seconds)
    expect(error.message).toContain(seconds ? `em ${seconds} segundo` : seconds === 0 ? 'Tente novamente' : 'Aguarde um pouco')
  })

  it('usa mensagem segura para sucesso com JSON inválido', async () => {
    await expect(readApiJson(new Response('<html>erro</html>'))).rejects.toMatchObject({
      status: 502, message: 'O serviço retornou uma resposta inválida. Tente novamente.',
    })
  })
})
