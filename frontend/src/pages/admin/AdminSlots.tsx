import { useState, type FormEvent } from 'react'
import { ApiError } from '../../api/client'
import { adminApi, catalogApi } from '../../api/endpoints'
import { Notice, Spinner } from '../../components/ui'
import { localInputToIso } from '../../lib/format'
import { useAsync } from '../../lib/useAsync'

export default function AdminSlots() {
  const zones = useAsync(() => catalogApi.zones(), [])
  const games = useAsync(() => catalogApi.games(), [])
  const [zoneId, setZoneId] = useState('')
  const [gameId, setGameId] = useState('')
  const [start, setStart] = useState('')
  const [count, setCount] = useState(4)
  const [standard, setStandard] = useState(150)
  const [premium, setPremium] = useState(250)
  const [msg, setMsg] = useState<{ tone: 'success' | 'warn'; text: string } | null>(null)

  async function generate(e: FormEvent) {
    e.preventDefault()
    try {
      const r = await adminApi.generateSlots({
        zoneId: Number(zoneId), gameId: Number(gameId), firstStart: localInputToIso(start), count,
        prices: { STANDARD: standard, PREMIUM: premium },
      })
      setMsg({ tone: 'success', text: `${r.created} slots created${r.skipped ? `, ${r.skipped} skipped (time already taken)` : ''}.` })
    } catch (err) {
      setMsg({ tone: 'warn', text: err instanceof ApiError ? err.message : 'Something went wrong' })
    }
  }

  if (zones.loading || games.loading) return <Spinner />

  return (
    <form onSubmit={generate} className="card max-w-xl space-y-3 p-5">
      <h2 className="font-display text-lg font-bold text-white">Generate one-hour slots</h2>
      <p className="text-violet-300/70">Creates back-to-back hourly slots for one game in one zone. Times that overlap an existing slot for the same device type are skipped.</p>
      {msg && <Notice tone={msg.tone}>{msg.text}</Notice>}
      <select aria-label="Zone" className="input" required value={zoneId} onChange={(e) => setZoneId(e.target.value)}>
        <option value="">Choose a zone</option>
        {zones.data?.map((z) => <option key={z.id} value={z.id}>{z.name} ({z.city})</option>)}
      </select>
      <select aria-label="Game" className="input" required value={gameId} onChange={(e) => setGameId(e.target.value)}>
        <option value="">Choose a game</option>
        {games.data?.map((g) => <option key={g.id} value={g.id}>{g.title} · {g.deviceType}</option>)}
      </select>
      <div className="grid grid-cols-2 gap-3">
        <div><label className="label" htmlFor="start">First slot starts</label>
          <input id="start" type="datetime-local" className="input" required value={start} onChange={(e) => setStart(e.target.value)} /></div>
        <div><label className="label" htmlFor="count">How many (1-24)</label>
          <input id="count" type="number" min={1} max={24} className="input" value={count} onChange={(e) => setCount(Number(e.target.value))} /></div>
        <div><label className="label" htmlFor="std">Standard price (₹)</label>
          <input id="std" type="number" min={1} className="input" value={standard} onChange={(e) => setStandard(Number(e.target.value))} /></div>
        <div><label className="label" htmlFor="prem">Premium price (₹)</label>
          <input id="prem" type="number" min={1} className="input" value={premium} onChange={(e) => setPremium(Number(e.target.value))} /></div>
      </div>
      <button className="btn-primary">Generate slots</button>
    </form>
  )
}
