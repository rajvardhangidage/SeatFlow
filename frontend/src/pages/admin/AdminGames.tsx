import { useState, type FormEvent } from 'react'
import { ApiError } from '../../api/client'
import { adminApi, catalogApi } from '../../api/endpoints'
import { DEVICE_TYPES, type DeviceType } from '../../api/types'
import { DeviceBadge, ErrorBox, Notice, Spinner } from '../../components/ui'
import { useAsync } from '../../lib/useAsync'

export default function AdminGames() {
  const games = useAsync(() => catalogApi.games(), [])
  const [form, setForm] = useState({ title: '', genre: '', deviceType: 'PC' as DeviceType, description: '' })
  const [msg, setMsg] = useState<{ tone: 'success' | 'warn'; text: string } | null>(null)

  async function create(e: FormEvent) {
    e.preventDefault()
    try {
      const g = await adminApi.createGame(form)
      setMsg({ tone: 'success', text: `"${g.title}" added.` })
      setForm({ title: '', genre: '', deviceType: 'PC', description: '' })
      games.reload()
    } catch (err) {
      setMsg({ tone: 'warn', text: err instanceof ApiError ? err.message : 'Something went wrong' })
    }
  }

  return (
    <div className="grid gap-6 lg:grid-cols-2">
      {msg && <div className="lg:col-span-2"><Notice tone={msg.tone}>{msg.text}</Notice></div>}
      <section className="card p-5">
        <h2 className="font-display mb-3 text-lg font-bold text-white">Games</h2>
        {games.loading && <Spinner />}
        {games.error && <ErrorBox message={games.error} onRetry={games.reload} />}
        <ul className="space-y-2">
          {games.data?.map((g) => (
            <li key={g.id} className="card flex items-center justify-between p-3">
              <span><span className="font-semibold text-white">{g.title}</span> <span className="text-sm text-violet-300/70">{g.genre}</span></span>
              <DeviceBadge type={g.deviceType} />
            </li>
          ))}
        </ul>
      </section>
      <form onSubmit={create} className="card h-fit space-y-3 p-5">
        <h2 className="font-display text-lg font-bold text-white">Add a game</h2>
        <input aria-label="Title" className="input" placeholder="Title" required value={form.title} onChange={(e) => setForm({ ...form, title: e.target.value })} />
        <input aria-label="Genre" className="input" placeholder="Genre" required value={form.genre} onChange={(e) => setForm({ ...form, genre: e.target.value })} />
        <select aria-label="Device type" className="input" value={form.deviceType} onChange={(e) => setForm({ ...form, deviceType: e.target.value as DeviceType })}>
          {DEVICE_TYPES.map((t) => <option key={t}>{t}</option>)}
        </select>
        <textarea aria-label="Description" className="input" placeholder="Description" value={form.description} onChange={(e) => setForm({ ...form, description: e.target.value })} />
        <button className="btn-primary">Add game</button>
      </form>
    </div>
  )
}
