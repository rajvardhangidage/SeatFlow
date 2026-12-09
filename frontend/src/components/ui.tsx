import { useEffect, useState, type ReactNode } from 'react'
import type { BookingStatus, DeviceType } from '../api/types'
import { DEVICE_ICON, DEVICE_LABEL, formatCountdown } from '../lib/format'

export function Spinner({ label = 'Loading' }: { label?: string }) {
  return (
    <div role="status" className="flex items-center justify-center gap-3 py-16 text-neon-cyan">
      <span className="h-5 w-5 animate-spin rounded-full border-2 border-neon-cyan border-t-transparent" />
      <span className="font-display text-sm uppercase tracking-widest">{label}…</span>
    </div>
  )
}

export function ErrorBox({ message, onRetry }: { message: string; onRetry?: () => void }) {
  return (
    <div role="alert" className="card border-neon-pink/50 p-4 text-neon-pink">
      <p>{message}</p>
      {onRetry && (
        <button className="btn-ghost mt-3" onClick={onRetry}>
          Try again
        </button>
      )}
    </div>
  )
}

export function Notice({ tone = 'info', children }: { tone?: 'info' | 'success' | 'warn'; children: ReactNode }) {
  const color =
    tone === 'success' ? 'border-neon-lime/50 text-neon-lime' : tone === 'warn' ? 'border-neon-amber/50 text-neon-amber' : 'border-neon-cyan/50 text-neon-cyan'
  return (
    <div role="status" className={`card p-3 ${color}`}>
      {children}
    </div>
  )
}

export function Empty({ title, hint }: { title: string; hint?: string }) {
  return (
    <div className="card p-10 text-center">
      <p className="font-display text-lg text-violet-100">{title}</p>
      {hint && <p className="mt-2 text-violet-300/70">{hint}</p>}
    </div>
  )
}

export function PageTitle({ kicker, title, children }: { kicker?: string; title: string; children?: ReactNode }) {
  return (
    <div className="mb-6 flex flex-wrap items-end justify-between gap-3">
      <div>
        {kicker && <p className="text-sm uppercase tracking-[0.3em] text-neon-cyan">{kicker}</p>}
        <h1 className="font-display text-3xl font-black text-white md:text-4xl">{title}</h1>
      </div>
      {children}
    </div>
  )
}

export function DeviceBadge({ type }: { type: DeviceType }) {
  return (
    <span className="chip border-neon-violet/50 bg-neon-violet/10 text-violet-200">
      <span aria-hidden>{DEVICE_ICON[type]}</span>
      {DEVICE_LABEL[type]}
    </span>
  )
}

const STATUS_STYLE: Record<BookingStatus, string> = {
  PENDING_PAYMENT: 'border-neon-amber/60 bg-neon-amber/10 text-neon-amber',
  PAYMENT_PROCESSING: 'border-neon-cyan/60 bg-neon-cyan/10 text-neon-cyan',
  CONFIRMED: 'border-neon-lime/60 bg-neon-lime/10 text-neon-lime',
  CANCELLED: 'border-neon-pink/60 bg-neon-pink/10 text-neon-pink',
  EXPIRED: 'border-line bg-panel-2 text-violet-300/70',
}

export function StatusBadge({ status }: { status: BookingStatus }) {
  return <span className={`chip ${STATUS_STYLE[status]}`}>{status.replace(/_/g, ' ')}</span>
}

/** Counts down to a moment and tells the parent when it is reached. */
export function Countdown({ until, onDone, now = () => Date.now() }: { until: string; onDone?: () => void; now?: () => number }) {
  const target = new Date(until).getTime()
  const [left, setLeft] = useState(() => target - now())

  useEffect(() => {
    const timer = setInterval(() => setLeft(target - now()), 500)
    return () => clearInterval(timer)
  }, [target, now])

  useEffect(() => {
    if (left <= 0) onDone?.()
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [left <= 0])

  const urgent = left < 60_000
  return (
    <span
      aria-label="Time left to pay"
      className={`font-display text-3xl font-black tabular-nums ${urgent ? 'text-neon-pink' : 'text-neon-cyan'}`}
    >
      {formatCountdown(left)}
    </span>
  )
}
