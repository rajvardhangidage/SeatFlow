import { useEffect, useState } from 'react'
import { Link, useLocation, useNavigate, useParams } from 'react-router-dom'
import { ApiError } from '../api/client'
import { bookingApi } from '../api/endpoints'
import { useAuth } from '../auth/AuthContext'
import { StationMap } from '../components/StationMap'
import { DeviceBadge, ErrorBox, Notice, PageTitle, Spinner } from '../components/ui'
import { formatDateTime, formatMoney } from '../lib/format'
import { dropUnavailable, toggleStation, totalFor } from '../lib/stations'
import { useAsync } from '../lib/useAsync'

const MAX_STATIONS = 10

export default function SlotPicker() {
  const slotId = Number(useParams().id)
  const { user } = useAuth()
  const navigate = useNavigate()
  const location = useLocation()
  // The floor plan refreshes every 8 seconds so people see stations being taken.
  const plan = useAsync(() => bookingApi.availability(slotId), [slotId], 8000)
  const [selected, setSelected] = useState<ReadonlySet<number>>(new Set())
  const [busy, setBusy] = useState(false)
  const [problem, setProblem] = useState<string | null>(null)

  useEffect(() => {
    if (plan.data) setSelected((s) => dropUnavailable(s, plan.data!.stations))
  }, [plan.data])

  if (plan.loading) return <Spinner label="Loading floor plan" />
  if (plan.error || !plan.data) return <div className="page"><ErrorBox message={plan.error ?? 'Slot not found'} onRetry={plan.reload} /></div>

  const data = plan.data
  const total = totalFor(data.stations, selected)
  const free = data.stations.filter((s) => s.state === 'AVAILABLE').length
  const chosen = data.stations.filter((s) => selected.has(s.stationId))

  async function hold() {
    if (!user) {
      navigate('/login', { state: { from: location.pathname } })
      return
    }
    setBusy(true)
    setProblem(null)
    try {
      const booking = await bookingApi.hold(slotId, [...selected])
      navigate(`/checkout/${booking.id}`)
    } catch (e) {
      setProblem(e instanceof ApiError ? e.message : 'Could not hold those stations')
      plan.reload()
    } finally {
      setBusy(false)
    }
  }

  return (
    <div className="page">
      <PageTitle kicker={`${data.zoneName} · ${formatDateTime(data.startTime)}`} title={data.gameTitle}>
        <DeviceBadge type={data.deviceType} />
      </PageTitle>

      <div className="grid gap-6 lg:grid-cols-[1fr_20rem]">
        <section className="card p-5" aria-label="Floor plan">
          <p className="mb-4 text-violet-300/80">{free} of {data.stations.length} stations free. Tap to select (up to {MAX_STATIONS}).</p>
          <StationMap stations={data.stations} selected={selected}
            onToggle={(id) => setSelected((s) => toggleStation(s, id, MAX_STATIONS))} />
        </section>

        <aside className="card h-fit p-5 lg:sticky lg:top-24">
          <h2 className="font-display text-lg font-bold text-white">Your squad</h2>
          {chosen.length === 0 ? (
            <p className="mt-3 text-violet-300/70">No stations picked yet.</p>
          ) : (
            <ul className="mt-3 space-y-1">
              {chosen.map((s) => (
                <li key={s.stationId} className="flex justify-between">
                  <span>{s.label} <span className="text-xs text-violet-300/60">{s.tier}</span></span>
                  <span className="text-neon-lime">{formatMoney(s.price)}</span>
                </li>
              ))}
            </ul>
          )}
          <div className="mt-4 flex items-baseline justify-between border-t border-line pt-3">
            <span className="uppercase tracking-widest text-violet-300/80">Total</span>
            <span className="font-display text-2xl font-black text-white">{formatMoney(total)}</span>
          </div>
          {problem && <div className="mt-3"><Notice tone="warn">{problem}</Notice></div>}
          <button className="btn-primary mt-4 w-full" disabled={selected.size === 0 || busy} onClick={hold}>
            {busy ? 'Holding…' : user ? 'Hold & continue' : 'Log in to book'}
          </button>
          <p className="mt-3 text-sm text-violet-300/60">We hold your stations for 10 minutes while you pay. The price is confirmed by the server.</p>
          {!user && <p className="mt-2 text-sm"><Link className="text-neon-cyan underline" to="/register">Create an account</Link></p>}
        </aside>
      </div>
    </div>
  )
}
