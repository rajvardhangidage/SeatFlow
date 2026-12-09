/**
 * One small fetch wrapper for the whole app.
 *
 * - The access token lives in memory only (not localStorage), so a script injected into the page
 *   cannot read it from storage. The refresh token is an HttpOnly cookie the browser sends itself.
 * - If a call gets 401 we try to refresh once, then repeat the call.
 * - Errors come back as RFC 9457 problem JSON; we turn them into one ApiError with a readable message.
 */
export class ApiError extends Error {
  readonly status: number
  /** Seconds the server asked us to wait (Retry-After on 429, 503 and 504), if it said. */
  readonly retryAfterSeconds?: number
  /** The gateway's X-Trace-Id: finds this exact request in Zipkin. */
  readonly traceId?: string

  constructor(status: number, message: string, retryAfterSeconds?: number, traceId?: string) {
    super(message)
    this.name = 'ApiError'
    this.status = status
    this.retryAfterSeconds = retryAfterSeconds
    this.traceId = traceId
  }
}

let accessToken: string | null = null
let refreshing: Promise<boolean> | null = null
let onSessionLost: () => void = () => {}
let onTokenRefreshed: (token: string) => void = () => {}

export function setAccessToken(token: string | null) {
  accessToken = token
}

export function getAccessToken() {
  return accessToken
}

export function setSessionHandlers(handlers: { onLost?: () => void; onRefreshed?: (token: string) => void }) {
  if (handlers.onLost) onSessionLost = handlers.onLost
  if (handlers.onRefreshed) onTokenRefreshed = handlers.onRefreshed
}

/** Asks auth-service for a new access token using the refresh cookie. Many callers share one request. */
export function refreshSession(): Promise<boolean> {
  if (!refreshing) {
    refreshing = (async () => {
      try {
        const res = await fetch('/api/auth/refresh', { method: 'POST', credentials: 'include' })
        if (!res.ok) return false
        const body = (await res.json()) as { accessToken: string }
        accessToken = body.accessToken
        onTokenRefreshed(body.accessToken)
        return true
      } catch {
        return false
      } finally {
        // Callers already waiting keep their reference to this promise; new callers start a fresh refresh.
        refreshing = null
      }
    })()
  }
  return refreshing
}

interface Options {
  method?: string
  body?: unknown
  headers?: Record<string, string>
  /** Set false for calls that never need a token (login, register). */
  auth?: boolean
}

async function send(path: string, options: Options): Promise<Response> {
  const headers: Record<string, string> = { Accept: 'application/json', ...options.headers }
  if (options.body !== undefined) headers['Content-Type'] = 'application/json'
  if (options.auth !== false && accessToken) headers.Authorization = `Bearer ${accessToken}`
  return fetch(path, {
    method: options.method ?? 'GET',
    headers,
    credentials: 'include',
    body: options.body === undefined ? undefined : JSON.stringify(options.body),
  })
}

/** Used when the server sent no readable message, e.g. nginx's own error page when the gateway is down. */
function fallbackMessage(status: number, retryAfter?: number): string {
  if (status === 429) {
    return retryAfter ? `Too many attempts. Please wait ${retryAfter} seconds and try again.` : 'Too many attempts. Please wait a moment and try again.'
  }
  if (status === 502 || status === 503 || status === 504) {
    return 'The service is temporarily unavailable. Please try again in a moment.'
  }
  return `Request failed (${status})`
}

async function toError(res: Response): Promise<ApiError> {
  const header = Number.parseInt(res.headers.get('Retry-After') ?? '', 10)
  const retryAfter = Number.isFinite(header) && header > 0 ? header : undefined
  let message = fallbackMessage(res.status, retryAfter)
  try {
    const problem = (await res.json()) as { detail?: string; title?: string; errors?: unknown }
    // The gateway and services write a message meant for people (e.g. "The catalog is temporarily unavailable").
    if (problem.detail) message = problem.detail
    else if (problem.title) message = problem.title
  } catch {
    /* body was not JSON; keep the fallback message */
  }
  const traceId = res.headers.get('X-Trace-Id') ?? undefined
  // For our own failures, give people something to quote when they report it.
  if (traceId && res.status >= 500) message = `${message} (error id: ${traceId})`
  return new ApiError(res.status, message, retryAfter, traceId)
}

export async function api<T>(path: string, options: Options = {}): Promise<T> {
  let res = await send(path, options)
  if (res.status === 401 && options.auth !== false && !path.startsWith('/api/auth/')) {
    if (await refreshSession()) {
      res = await send(path, options)
    } else {
      accessToken = null
      onSessionLost()
    }
  }
  if (!res.ok) throw await toError(res)
  if (res.status === 204) return undefined as T
  const text = await res.text()
  return (text ? JSON.parse(text) : undefined) as T
}
