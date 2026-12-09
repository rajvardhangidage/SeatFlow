import type { DeviceType } from '../api/types'

const money = new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR', maximumFractionDigits: 0 })

export function formatMoney(value: number): string {
  return money.format(value)
}

export function formatTime(iso: string): string {
  return new Date(iso).toLocaleTimeString('en-IN', { hour: 'numeric', minute: '2-digit', hour12: true })
}

export function formatDayLabel(iso: string): string {
  return new Date(iso).toLocaleDateString('en-IN', { weekday: 'short', day: 'numeric', month: 'short' })
}

export function formatDateTime(iso: string): string {
  return `${formatDayLabel(iso)}, ${formatTime(iso)}`
}

/** A key that is the same for every moment of the same local calendar day. */
export function dayKey(iso: string): string {
  const d = new Date(iso)
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`
}

export function formatCountdown(msLeft: number): string {
  const total = Math.max(0, Math.ceil(msLeft / 1000))
  const m = Math.floor(total / 60)
  const s = total % 60
  return `${String(m).padStart(2, '0')}:${String(s).padStart(2, '0')}`
}

export const DEVICE_LABEL: Record<DeviceType, string> = {
  PC: 'Gaming PC',
  CONSOLE: 'Console',
  VR: 'VR Rig',
  ARCADE: 'Arcade',
}

export const DEVICE_ICON: Record<DeviceType, string> = { PC: '🖥️', CONSOLE: '🎮', VR: '🥽', ARCADE: '🕹️' }

/** "2026-12-10T19:30" typed in a datetime-local box -> ISO instant. */
export function localInputToIso(value: string): string {
  return new Date(value).toISOString()
}
