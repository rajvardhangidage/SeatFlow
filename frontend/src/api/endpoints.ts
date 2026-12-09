import { api } from './client'
import type {
  AuthResponse, Booking, BookingStatus, DeviceType, Game, GenerateSlotsResult, Page, PaymentMethod,
  Slot, SlotAvailability, Station, Tier, User, Zone,
} from './types'

function qs(params: Record<string, string | number | undefined | null>) {
  const entries = Object.entries(params).filter(([, v]) => v !== undefined && v !== null && v !== '')
  return entries.length ? '?' + new URLSearchParams(entries.map(([k, v]) => [k, String(v)])).toString() : ''
}

export const authApi = {
  register: (email: string, password: string, displayName: string) =>
    api<AuthResponse>('/api/auth/register', { method: 'POST', body: { email, password, displayName }, auth: false }),
  login: (email: string, password: string) =>
    api<AuthResponse>('/api/auth/login', { method: 'POST', body: { email, password }, auth: false }),
  logout: () => api<void>('/api/auth/logout', { method: 'POST', auth: false }),
  me: () => api<User>('/api/auth/me'),
}

export const catalogApi = {
  zones: () => api<Zone[]>('/api/catalog/zones', { auth: false }),
  zone: (id: number) => api<Zone>(`/api/catalog/zones/${id}`, { auth: false }),
  stations: (zoneId: number) => api<Station[]>(`/api/catalog/zones/${zoneId}/stations`, { auth: false }),
  games: (deviceType?: DeviceType) => api<Game[]>('/api/catalog/games' + qs({ deviceType }), { auth: false }),
  game: (id: number) => api<Game>(`/api/catalog/games/${id}`, { auth: false }),
  slots: (p: { from?: string; to?: string; zoneId?: number; gameId?: number; deviceType?: DeviceType }) =>
    api<Slot[]>('/api/catalog/slots' + qs(p), { auth: false }),
  slot: (id: number) => api<Slot>(`/api/catalog/slots/${id}`, { auth: false }),
}

export const bookingApi = {
  availability: (slotId: number) =>
    api<SlotAvailability>(`/api/booking/slots/${slotId}/stations`, { auth: false }),
  hold: (slotId: number, stationIds: number[]) =>
    api<Booking>('/api/booking/holds', { method: 'POST', body: { slotId, stationIds } }),
  mine: () => api<Booking[]>('/api/booking/bookings'),
  one: (id: number) => api<Booking>(`/api/booking/bookings/${id}`),
  pay: (id: number, method: PaymentMethod, idempotencyKey: string, simulate?: 'SUCCESS' | 'FAIL') =>
    api<Booking>(`/api/booking/bookings/${id}/pay`, {
      method: 'POST',
      body: { method, simulate: simulate ?? null },
      headers: { 'Idempotency-Key': idempotencyKey },
    }),
  cancel: (id: number) => api<Booking>(`/api/booking/bookings/${id}/cancel`, { method: 'POST' }),
}

export const adminApi = {
  createZone: (body: { name: string; city: string; address: string; description: string }) =>
    api<Zone>('/api/catalog/admin/zones', { method: 'POST', body }),
  createStationBlock: (zoneId: number, body: {
    deviceType: DeviceType; tier: Tier; labelPrefix: string; rows: number; cols: number; startRow: number; specs: string
  }) => api<Station[]>(`/api/catalog/admin/zones/${zoneId}/stations/block`, { method: 'POST', body }),
  deactivateStation: (id: number) => api<void>(`/api/catalog/admin/stations/${id}`, { method: 'DELETE' }),
  createGame: (body: { title: string; genre: string; deviceType: DeviceType; description: string }) =>
    api<Game>('/api/catalog/admin/games', { method: 'POST', body }),
  generateSlots: (body: {
    zoneId: number; gameId: number; firstStart: string; count: number; prices: Record<string, number>
  }) => api<GenerateSlotsResult>('/api/catalog/admin/slots/generate', { method: 'POST', body }),
  bookings: (status?: BookingStatus, page = 0, size = 20) =>
    api<Page<Booking>>('/api/booking/admin/bookings' + qs({ status, page, size })),
  retryRefund: (id: number) =>
    api<Booking>(`/api/booking/admin/bookings/${id}/retry-refund`, { method: 'POST' }),
}
