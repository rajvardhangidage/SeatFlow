import { useState } from 'react'
import { Link } from 'react-router-dom'
import { ApiError } from '../api/client'
import { bookingApi } from '../api/endpoints'
import { Empty, ErrorBox, Notice, PageTitle, Spinner, StatusBadge } from '../components/ui'
import { formatDateTime, formatMoney } from '../lib/format'
import { useAsync } from '../lib/useAsync'

export default function MyBookings() {
  const list = useAsync(() => bookingApi.mine(), [])
  const [confirming, setConfirming] = useState<number | null>(null)
  const [message, setMessage] = useState<string | null>(null)

  async function cancel(id: number) {
    try {
      const result = await bookingApi.cancel(id)
      setMessage(result.refundStatus === 'REFUNDED' ? 'Booking cancelled and refunded.' : result.refundStatus === 'PENDING' || result.refundStatus === 'REFUND_FAILED' ? 'Booking cancelled. Your refund is being processed.' : 'Booking cancelled.')
    } catch (e) {
      setMessage(e instanceof ApiError ? e.message : 'Could not cancel')
    } finally {
      setConfirming(null)
      list.reload()
    }
  }

  return (
    <div className="page">
      <PageTitle kicker="Your history" title="My bookings" />
      {message && <div className="mb-4"><Notice>{message}</Notice></div>}
      {list.loading && <Spinner />}
      {list.error && <ErrorBox message={list.error} onRetry={list.reload} />}
      {list.data?.length === 0 && <Empty title="No bookings yet" hint="Your sessions will show up here." />}
      <div className="space-y-4">
        {list.data?.map((b) => (
          <article key={b.id} className="card p-5">
            <div className="flex flex-wrap items-start justify-between gap-3">
              <div>
                <h2 className="font-display text-xl font-bold text-white">{b.slot.gameTitle}</h2>
                <p className="text-violet-300/80">{b.slot.zoneName} · {formatDateTime(b.slot.startTime)}</p>
                <p className="mt-1 text-sm text-violet-300/60">{b.stations.map((s) => s.label).join(', ')}</p>
              </div>
              <div className="text-right">
                <StatusBadge status={b.status} />
                <p className="mt-2 font-display text-lg text-white">{formatMoney(b.totalAmount)}</p>
              </div>
            </div>
            {b.ticketCode && <p className="mt-3 font-display tracking-widest text-neon-lime">{b.ticketCode}</p>}
            {b.refundStatus && b.refundStatus !== 'NONE' && <p className="mt-1 text-sm text-neon-amber">Refund: {b.refundStatus.replace('_', ' ').toLowerCase()}</p>}
            <div className="mt-4 flex flex-wrap gap-3">
              {b.status === 'PAYMENT_PROCESSING' && <Link to={`/checkout/${b.id}`} className="btn-ghost">Check payment</Link>}
              {b.status === 'PENDING_PAYMENT' && <Link to={`/checkout/${b.id}`} className="btn-primary">Pay now</Link>}
              {b.status === 'CONFIRMED' && confirming !== b.id && (
                <button className="btn-danger" onClick={() => setConfirming(b.id)}>Cancel booking</button>
              )}
              {confirming === b.id && (
                <>
                  <span className="self-center text-neon-amber">Cancel and refund this booking?</span>
                  <button className="btn-danger" onClick={() => cancel(b.id)}>Yes, cancel</button>
                  <button className="btn-ghost" onClick={() => setConfirming(null)}>Keep it</button>
                </>
              )}
            </div>
          </article>
        ))}
      </div>
    </div>
  )
}
