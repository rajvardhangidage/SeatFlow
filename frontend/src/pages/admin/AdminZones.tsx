import { useState, type FormEvent } from 'react'
import { ApiError } from '../../api/client'
import { adminApi, catalogApi } from '../../api/endpoints'
import { DEVICE_TYPES, TIERS, type DeviceType, type Tier } from '../../api/types'
import { ErrorBox, Notice, Spinner } from '../../components/ui'
import { useAsync } from '../../lib/useAsync'

export default function AdminZones() {
  const zones = useAsync(() => catalogApi.zones(), [])
  const [zoneId, setZoneId] = useState<number | null>(null)
  const stations = useAsync(() => (zoneId ? catalogApi.stations(zoneId) : Promise.resolve([])), [zoneId])
  const [msg, setMsg] = useState<{ tone: 'success' | 'warn'; text: string } | null>(null)

  const [zone, setZone] = useState({ name: '', city: '', address: '', description: '' })
  const [block, setBlock] = useState({
    deviceType: 'PC' as DeviceType, tier: 'STANDARD' as Tier, labelPrefix: 'PC', rows: 2, cols: 4, startRow: 1, specs: '',
  })

  const fail = (e: unknown) => setMsg({ tone: 'warn', text: e instanceof ApiError ? e.message : 'Something went wrong' })

  async function createZone(e: FormEvent) {
    e.preventDefault()
    try {
      const z = await adminApi.createZone(zone)
      setMsg({ tone: 'success', text: `Zone "${z.name}" created.` })
      setZone({ name: '', city: '', address: '', description: '' })
      setZoneId(z.id)
      zones.reload()
    } catch (err) { fail(err) }
  }

  async function createBlock(e: FormEvent) {
    e.preventDefault()
    if (!zoneId) return
    try {
      const made = await adminApi.createStationBlock(zoneId, block)
      setMsg({ tone: 'success', text: `${made.length} stations added.` })
      stations.reload()
      zones.reload()
    } catch (err) { fail(err) }
  }

  async function deactivate(id: number) {
    try {
      await adminApi.deactivateStation(id)
      stations.reload()
      zones.reload()
    } catch (err) { fail(err) }
  }

  return (
    <div className="grid gap-6 lg:grid-cols-2">
      {msg && <div className="lg:col-span-2"><Notice tone={msg.tone}>{msg.text}</Notice></div>}

      <section className="card p-5">
        <h2 className="font-display mb-3 text-lg font-bold text-white">Zones</h2>
        {zones.loading && <Spinner />}
        {zones.error && <ErrorBox message={zones.error} onRetry={zones.reload} />}
        <ul className="space-y-2">
          {zones.data?.map((z) => (
            <li key={z.id}>
              <button className={`card w-full p-3 text-left ${zoneId === z.id ? 'border-neon-cyan' : ''}`} onClick={() => setZoneId(z.id)}>
                <span className="font-semibold text-white">{z.name}</span>
                <span className="ml-2 text-sm text-violet-300/70">{z.city}</span>
              </button>
            </li>
          ))}
        </ul>

        <form onSubmit={createZone} className="mt-6 space-y-3 border-t border-line pt-4">
          <h3 className="label">New zone</h3>
          <input aria-label="Zone name" className="input" placeholder="Name" required value={zone.name} onChange={(e) => setZone({ ...zone, name: e.target.value })} />
          <input aria-label="City" className="input" placeholder="City" required value={zone.city} onChange={(e) => setZone({ ...zone, city: e.target.value })} />
          <input aria-label="Address" className="input" placeholder="Address" required value={zone.address} onChange={(e) => setZone({ ...zone, address: e.target.value })} />
          <textarea aria-label="Description" className="input" placeholder="Description" value={zone.description} onChange={(e) => setZone({ ...zone, description: e.target.value })} />
          <button className="btn-primary">Create zone</button>
        </form>
      </section>

      <section className="card p-5">
        <h2 className="font-display mb-3 text-lg font-bold text-white">Stations {zoneId ? '' : '(pick a zone)'}</h2>
        {zoneId && (
          <>
            <ul className="mb-4 grid max-h-64 grid-cols-2 gap-2 overflow-auto sm:grid-cols-3">
              {stations.data?.map((s) => (
                <li key={s.id} className="card flex items-center justify-between p-2 text-sm">
                  <span>{s.label}<span className="block text-xs text-violet-300/60">{s.deviceType} · {s.tier} · r{s.gridRow}c{s.gridCol}</span></span>
                  <button className="text-neon-pink" aria-label={`Deactivate ${s.label}`} onClick={() => deactivate(s.id)}>✕</button>
                </li>
              ))}
            </ul>
            <form onSubmit={createBlock} className="space-y-3 border-t border-line pt-4">
              <h3 className="label">Add a block of stations</h3>
              <div className="grid grid-cols-2 gap-3">
                <select aria-label="Device type" className="input" value={block.deviceType} onChange={(e) => setBlock({ ...block, deviceType: e.target.value as DeviceType })}>
                  {DEVICE_TYPES.map((t) => <option key={t}>{t}</option>)}
                </select>
                <select aria-label="Tier" className="input" value={block.tier} onChange={(e) => setBlock({ ...block, tier: e.target.value as Tier })}>
                  {TIERS.map((t) => <option key={t}>{t}</option>)}
                </select>
                <input aria-label="Label prefix" className="input" required value={block.labelPrefix} onChange={(e) => setBlock({ ...block, labelPrefix: e.target.value })} />
                <input aria-label="Start row" type="number" min={1} className="input" value={block.startRow} onChange={(e) => setBlock({ ...block, startRow: Number(e.target.value) })} />
                <input aria-label="Rows" type="number" min={1} max={20} className="input" value={block.rows} onChange={(e) => setBlock({ ...block, rows: Number(e.target.value) })} />
                <input aria-label="Columns" type="number" min={1} max={20} className="input" value={block.cols} onChange={(e) => setBlock({ ...block, cols: Number(e.target.value) })} />
              </div>
              <input aria-label="Specs" className="input" placeholder="Specs, e.g. RTX 4070, 240Hz" value={block.specs} onChange={(e) => setBlock({ ...block, specs: e.target.value })} />
              <button className="btn-primary">Add stations</button>
            </form>
          </>
        )}
      </section>
    </div>
  )
}
