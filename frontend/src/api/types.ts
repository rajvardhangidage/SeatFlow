export type DeviceType = 'PC' | 'CONSOLE' | 'VR' | 'ARCADE'
export type Tier = 'STANDARD' | 'PREMIUM'
export type StationState = 'AVAILABLE' | 'HELD' | 'BOOKED'
export type BookingStatus = 'PENDING_PAYMENT' | 'PAYMENT_PROCESSING' | 'CONFIRMED' | 'CANCELLED' | 'EXPIRED'
export type PaymentMethod = 'CARD' | 'UPI' | 'WALLET'

export const DEVICE_TYPES: DeviceType[] = ['PC', 'CONSOLE', 'VR', 'ARCADE']
export const TIERS: Tier[] = ['STANDARD', 'PREMIUM']

export interface User {
  id: number
  email: string
  displayName: string
  role: 'USER' | 'ADMIN'
}

export interface AuthResponse {
  accessToken: string
  tokenType: string
  expiresIn: number
  user: User
}

export interface Zone {
  id: number
  name: string
  city: string
  address: string
  description: string | null
  stationCounts: Record<string, number>
}

export interface Station {
  id: number
  zoneId: number
  label: string
  deviceType: DeviceType
  tier: Tier
  specs: string | null
  gridRow: number
  gridCol: number
  status: string
}

export interface Game {
  id: number
  title: string
  genre: string
  deviceType: DeviceType
  description: string | null
}

export interface Slot {
  id: number
  zoneId: number
  zoneName: string
  city: string
  gameId: number
  gameTitle: string
  genre: string
  deviceType: DeviceType
  startTime: string
  endTime: string
  prices: Record<string, number>
  stationCount: number
}

export interface StationAvailability {
  stationId: number
  label: string
  tier: Tier
  gridRow: number
  gridCol: number
  price: number
  state: StationState
}

export interface SlotAvailability {
  slotId: number
  zoneId: number
  zoneName: string
  gameTitle: string
  deviceType: DeviceType
  startTime: string
  endTime: string
  stations: StationAvailability[]
}

export interface BookingStation {
  stationId: number
  label: string
  tier: Tier
  price: number
}

export interface SlotInfo {
  slotId: number
  zoneId: number
  zoneName: string
  gameTitle: string
  deviceType: DeviceType
  startTime: string
  endTime: string
}

export interface Booking {
  id: number
  userId: number
  status: BookingStatus
  slot: SlotInfo
  stations: BookingStation[]
  totalAmount: number
  holdExpiresAt: string | null
  ticketCode: string | null
  refundStatus: string | null
  cancelReason: string | null
  createdAt: string
}

export interface Page<T> {
  items: T[]
  total: number
  page: number
  size: number
}

export interface GenerateSlotsResult {
  created: number
  skipped: number
  slotIds: number[]
}
