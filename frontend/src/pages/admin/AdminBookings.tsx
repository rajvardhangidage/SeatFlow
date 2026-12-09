import { useState } from 'react'
import { ApiError } from '../../api/client'
import { adminApi } from '../../api/endpoints'
import type { BookingStatus } from '../../api/types'
import { Empty, ErrorBox, Notice, Spinner, StatusBadge } from '../../components/ui'
import { formatDateTime, formatMoney } from '../../lib/format'
import { useAsync } from '../../lib/useAsync'

const STATUSES: BookingStatus[] = ['PENDING_PAYMENT', 'PAYMENT_PROCESSING', 'CONFIRMED', 'CANCELLED', 'EXPIRED']

export default function AdminBookings() {
  const [status, setStatus] = useState<BookingStatus | ''>('')
  const [page, setPage] = useState(0)
  const list = useAsync(() => adminApi.bookings(status || undefined, page), [status, page])
  const [msg, setMsg] = useState<string | null>(null)

  async function retry(id: number) {
    try {
      const b = await adminApi.retryRefund(id)
      setMsg(`Booking #${id} refund: ${b.refundStatus ?? 'n/a'}`)
    } catch (e) {
      setMsg(e instanceof ApiError ? e.message : 'Retry failed')
    }
    list.reload()
  }

  const lastPage = list.data ? Math.max(0, Math.ceil(list.data.total / list.data.size) - 1) : 0

  return (
    <section className="card p-5">
      <div className="mb-4 flex flex-wrap items-center gap-3">
        <h2 className="font-display text-lg font-bold text-white">All bookings</h2>
        <select aria-label="Status filter" className="input !w-auto" value={status}
          onChange={(e) => { setStatus(e.target.value as BookingStatus | ''); setPage(0) }}>
          <option value="">All statuses</option>
          {STATUSES.map((s) => <option key={s}>{s}</option>)}
        </select>
      </div>
      {msg && <div className="mb-4"><Notice>{msg}</Notice></div>}
      {list.loading && <Spinner />}
      {list.error && <ErrorBox message={list.error} onRetry={list.reload} />}
      {list.data?.items.length === 0 && <Empty title="No bookings match" />}
      {list.data && list.data.items.length > 0 && (
        <div className="overflow-x-auto">
          <table className="w-full text-left">
            <thead className="text-xs uppercase tracking-widest text-violet-300/70">
              <tr><th className="p-2">#</th><th className="p-2">Game</th><th className="p-2">When</th><th className="p-2">Stations</th><th className="p-2">Total</th><th className="p-2">Status</th><th className="p-2">Refund</th><th /></tr>
            </thead>
            <tbody>
              {list.data.items.map((b) => (
                <tr key={b.id} className="border-t border-line">
                  <td className="p-2">{b.id}</td>
                  <td className="p-2">{b.slot.gameTitle}<span className="block text-xs text-violet-300/60">{b.slot.zoneName}</span></td>
                  <td className="p-2 text-sm">{formatDateTime(b.slot.startTime)}</td>
                  <td className="p-2 text-sm">{b.stations.map((s) => s.label).join(', ')}</td>
                  <td className="p-2">{formatMoney(b.totalAmount)}</td>
                  <td className="p-2"><StatusBadge status={b.status} /></td>
                  <td className="p-2 text-sm">{b.refundStatus && b.refundStatus !== 'NONE' ? b.refundStatus.replace('_', ' ').toLowerCase() : '-'}</td>
                  <td className="p-2">{b.refundStatus === 'REFUND_FAILED' && <button className="btn-ghost !py-1 text-sm" onClick={() => retry(b.id)}>Retry refund</button>}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
      )}
      <div className="mt-4 flex items-center gap-3">
        <button className="btn-ghost" disabled={page === 0} onClick={() => setPage(page - 1)}>Previous</button>
        <span className="text-violet-300/80">Page {page + 1} of {lastPage + 1}</span>
        <button className="btn-ghost" disabled={page >= lastPage} onClick={() => setPage(page + 1)}>Next</button>
      </div>
    </section>
  )
}
