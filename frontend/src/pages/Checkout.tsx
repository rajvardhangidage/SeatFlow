import { useEffect, useRef, useState } from 'react'
import { Link, useParams } from 'react-router-dom'
import { ApiError } from '../api/client'
import { bookingApi } from '../api/endpoints'
import type { Booking, PaymentMethod } from '../api/types'
import { Countdown, ErrorBox, Notice, PageTitle, Spinner, StatusBadge } from '../components/ui'
import { formatDateTime, formatMoney } from '../lib/format'
import { useAsync } from '../lib/useAsync'

const METHODS: { id: PaymentMethod; label: string; icon: string }[] = [
  { id: 'UPI', label: 'UPI', icon: '📲' },
  { id: 'CARD', label: 'Card', icon: '💳' },
  { id: 'WALLET', label: 'Wallet', icon: '👛' },
]

/** After Pay, payment happens in the background (Kafka), so we ask the server again until it has an answer. */
export const POLL_EVERY_MS = 1500
export const GIVE_UP_AFTER_MS = 60_000

export default function Checkout() {
  const id = Number(useParams().id)
  const loaded = useAsync(() => bookingApi.one(id), [id])
  const [updated, setUpdated] = useState<Booking | null>(null)
  const [method, setMethod] = useState<PaymentMethod>('UPI')
  const [simulateFail, setSimulateFail] = useState(false)
  const [busy, setBusy] = useState(false)
  const [problem, setProblem] = useState<string | null>(null)
  // One key per checkout page: pressing Pay twice (or a retry after a timeout) charges once.
  const idempotencyKey = useRef(crypto.randomUUID())

  const [waitedTooLong, setWaitedTooLong] = useState(false)

  const booking = updated ?? loaded.data
  const processing = booking?.status === 'PAYMENT_PROCESSING'

  useEffect(() => {
    if (!processing) {
      setWaitedTooLong(false)
      return
    }
    const startedAt = Date.now()
    const timer = setInterval(async () => {
      if (Date.now() - startedAt > GIVE_UP_AFTER_MS) {
        setWaitedTooLong(true)
        clearInterval(timer)
        return
      }
      try {
        setUpdated(await bookingApi.one(id))
      } catch { /* try again on the next tick */ }
    }, POLL_EVERY_MS)
    return () => clearInterval(timer)
  }, [processing, id])

  if (loaded.loading) return <Spinner />
  if (loaded.error || !booking) return <div className="page"><ErrorBox message={loaded.error ?? 'Booking not found'} /></div>

  async function refreshFromServer() {
    try {
      setUpdated(await bookingApi.one(id))
    } catch { /* keep what we have */ }
  }

  async function pay() {
    setBusy(true)
    setProblem(null)
    try {
      setUpdated(await bookingApi.pay(id, method, idempotencyKey.current, simulateFail ? 'FAIL' : undefined))
    } catch (e) {
      setProblem(e instanceof ApiError ? e.message : 'Payment failed')
      await refreshFromServer()
    } finally {
      setBusy(false)
    }
  }

  async function cancel() {
    setBusy(true)
    try {
      setUpdated(await bookingApi.cancel(id))
    } catch (e) {
      setProblem(e instanceof ApiError ? e.message : 'Could not cancel')
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="page max-w-3xl">
      <PageTitle kicker="Checkout" title={booking.slot.gameTitle}>
        <StatusBadge status={booking.status} />
      </PageTitle>

      <section className="card p-5">
        <p className="text-lg text-white">{booking.slot.zoneName}</p>
        <p className="text-violet-300/80">{formatDateTime(booking.slot.startTime)}</p>
        <ul className="mt-4 divide-y divide-line">
          {booking.stations.map((s) => (
            <li key={s.stationId} className="flex justify-between py-2">
              <span>{s.label} <span className="text-xs text-violet-300/60">{s.tier}</span></span>
              <span>{formatMoney(s.price)}</span>
            </li>
          ))}
        </ul>
        <div className="mt-3 flex justify-between border-t border-line pt-3">
          <span className="uppercase tracking-widest text-violet-300/80">Total</span>
          <span className="font-display text-2xl font-black text-white">{formatMoney(booking.totalAmount)}</span>
        </div>
      </section>

      {problem && <div className="mt-4"><Notice tone="warn">{problem}</Notice></div>}

      {booking.status === 'PENDING_PAYMENT' && booking.holdExpiresAt && (
        <section className="card mt-4 p-5">
          <div className="flex flex-wrap items-center justify-between gap-3">
            <p className="uppercase tracking-widest text-violet-300/80">Stations held for you</p>
            <Countdown until={booking.holdExpiresAt} onDone={refreshFromServer} />
          </div>
          <fieldset className="mt-4">
            <legend className="label">Pay with</legend>
            <div className="flex flex-wrap gap-2">
              {METHODS.map((m) => (
                <label key={m.id} className={`card cursor-pointer px-4 py-2 ${method === m.id ? 'border-neon-cyan text-neon-cyan' : ''}`}>
                  <input type="radio" name="method" className="sr-only" checked={method === m.id} onChange={() => setMethod(m.id)} />
                  <span aria-hidden>{m.icon}</span> {m.label}
                </label>
              ))}
            </div>
          </fieldset>
          <label className="mt-4 flex items-center gap-2 text-sm text-violet-300/70">
            <input type="checkbox" checked={simulateFail} onChange={(e) => setSimulateFail(e.target.checked)} />
            Demo: make this payment fail
          </label>
          <div className="mt-5 flex flex-wrap gap-3">
            <button className="btn-primary" disabled={busy} onClick={pay}>
              {busy ? 'Processing…' : `Pay ${formatMoney(booking.totalAmount)}`}
            </button>
            <button className="btn-danger" disabled={busy} onClick={cancel}>Release stations</button>
          </div>
        </section>
      )}

      {booking.status === 'PAYMENT_PROCESSING' && (
        <section className="card mt-4 p-5" aria-live="polite">
          <p className="text-neon-cyan">Processing your payment…</p>
          <p className="mt-1 text-sm text-violet-300/70">Your stations are reserved while the payment goes through. This page updates by itself.</p>
          {waitedTooLong && (
            <div className="mt-3">
              <Notice tone="warn">This is taking longer than usual. You do not need to pay again: check "My bookings" in a minute.</Notice>
              <Link to="/bookings" className="btn-ghost mt-3">My bookings</Link>
            </div>
          )}
        </section>
      )}

      {booking.status === 'CONFIRMED' && (
        <section className="card scanlines relative mt-4 overflow-hidden border-neon-lime/60 p-6 text-center">
          <p className="text-sm uppercase tracking-[0.4em] text-neon-lime">You're in</p>
          <p className="font-display mt-2 text-4xl font-black text-white">{booking.ticketCode}</p>
          <p className="mt-2 text-violet-300/80">Show this code at the front desk.</p>
          <Link to="/bookings" className="btn-ghost mt-4">My bookings</Link>
        </section>
      )}

      {(booking.status === 'EXPIRED' || booking.status === 'CANCELLED') && (
        <section className="card mt-4 p-5">
          <p className="text-violet-100">
            {booking.status === 'EXPIRED' ? 'The 10 minutes ran out and the stations went back on the floor.' : booking.cancelReason ?? 'This booking was cancelled.'}
          </p>
          <Link to={`/slots/${booking.slot.slotId}`} className="btn-primary mt-4">Pick stations again</Link>
        </section>
      )}
    </div>
  )
}
