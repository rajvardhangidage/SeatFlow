import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { api, ApiError, getAccessToken, setAccessToken } from './client'

const json = (status: number, body: unknown) =>
  new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } })

describe('api client', () => {
  const fetchMock = vi.fn()
  beforeEach(() => {
    vi.stubGlobal('fetch', fetchMock)
    fetchMock.mockReset()
    setAccessToken(null)
  })
  afterEach(() => vi.unstubAllGlobals())

  it('sends the access token as a bearer header', async () => {
    setAccessToken('abc')
    fetchMock.mockResolvedValueOnce(json(200, { ok: true }))
    await api('/api/booking/bookings')
    const headers = fetchMock.mock.calls[0][1].headers as Record<string, string>
    expect(headers.Authorization).toBe('Bearer abc')
  })

  it('refreshes once on 401 and repeats the call with the new token', async () => {
    setAccessToken('old')
    fetchMock
      .mockResolvedValueOnce(json(401, {}))
      .mockResolvedValueOnce(json(200, { accessToken: 'new' }))
      .mockResolvedValueOnce(json(200, { hello: 'world' }))
    const result = await api<{ hello: string }>('/api/booking/bookings')
    expect(result.hello).toBe('world')
    expect(fetchMock.mock.calls[1][0]).toBe('/api/auth/refresh')
    expect(getAccessToken()).toBe('new')
    expect((fetchMock.mock.calls[2][1].headers as Record<string, string>).Authorization).toBe('Bearer new')
  })

  it('gives up and clears the token when refresh fails', async () => {
    setAccessToken('old')
    fetchMock.mockResolvedValueOnce(json(401, {})).mockResolvedValueOnce(json(401, {}))
    await expect(api('/api/booking/bookings')).rejects.toBeInstanceOf(ApiError)
    expect(getAccessToken()).toBeNull()
  })

  it('turns problem JSON into a readable error', async () => {
    fetchMock.mockResolvedValueOnce(json(409, { title: 'Conflict', detail: 'Station PC-01 is already taken' }))
    await expect(api('/api/booking/holds', { method: 'POST', body: {} })).rejects.toMatchObject({
      status: 409,
      message: 'Station PC-01 is already taken',
    })
  })

  it('shows the gateway message when a service is down and keeps Retry-After', async () => {
    fetchMock.mockResolvedValueOnce(
      new Response(JSON.stringify({ status: 503, detail: 'The catalog is temporarily unavailable. Please try again in a moment.' }), {
        status: 503,
        headers: { 'Content-Type': 'application/problem+json', 'Retry-After': '10' },
      }),
    )
    await expect(api('/api/catalog/zones')).rejects.toMatchObject({
      status: 503,
      message: 'The catalog is temporarily unavailable. Please try again in a moment.',
      retryAfterSeconds: 10,
    })
  })

  it('does not blame the payment service for every timeout', async () => {
    fetchMock.mockResolvedValueOnce(
      new Response(JSON.stringify({ detail: 'The booking service took too long to answer. Please try again in a moment.' }), { status: 504 }),
    )
    await expect(api('/api/booking/holds', { method: 'POST', body: {} })).rejects.toThrow('The booking service took too long')
  })

  it('explains a rate limit even without a message body', async () => {
    fetchMock.mockResolvedValueOnce(new Response('', { status: 429, headers: { 'Retry-After': '42' } }))
    await expect(api('/api/auth/login', { method: 'POST', body: {}, auth: false })).rejects.toMatchObject({
      status: 429,
      message: 'Too many attempts. Please wait 42 seconds and try again.',
      retryAfterSeconds: 42,
    })
  })

  it('gives a friendly message when nginx answers with an HTML error page', async () => {
    fetchMock.mockResolvedValueOnce(new Response('<html>502 Bad Gateway</html>', { status: 502 }))
    await expect(api('/api/catalog/zones')).rejects.toThrow('The service is temporarily unavailable')
  })

  it('does not try to refresh failed logins', async () => {
    fetchMock.mockResolvedValueOnce(json(401, { detail: 'Invalid email or password' }))
    await expect(api('/api/auth/login', { method: 'POST', body: {}, auth: false })).rejects.toThrow('Invalid email or password')
    expect(fetchMock).toHaveBeenCalledTimes(1)
  })

  it('adds the error id to messages about server failures so users can report it', async () => {
    const traceId = '4bf92f3577b34da6a3ce929d0e0e4736'
    fetchMock.mockResolvedValueOnce(
      new Response(JSON.stringify({ detail: 'Something went wrong on our side.' }), {
        status: 500,
        headers: { 'Content-Type': 'application/problem+json', 'X-Trace-Id': traceId },
      }),
    )
    await expect(api('/api/catalog/zones', { auth: false })).rejects.toMatchObject({
      status: 500,
      traceId,
      message: `Something went wrong on our side. (error id: ${traceId})`,
    })
  })

  it('keeps the trace id but not in the message for mistakes the user can fix', async () => {
    fetchMock.mockResolvedValueOnce(
      new Response(JSON.stringify({ detail: 'That station is already taken.' }), {
        status: 409,
        headers: { 'Content-Type': 'application/problem+json', 'X-Trace-Id': 'abc' },
      }),
    )
    await expect(api('/api/booking/holds', { auth: false })).rejects.toMatchObject({
      status: 409,
      traceId: 'abc',
      message: 'That station is already taken.',
    })
  })
})
