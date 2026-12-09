import { Link } from 'react-router-dom'
import type { Game, Slot, Zone } from '../api/types'
import { DEVICE_ICON, formatMoney, formatTime } from '../lib/format'
import { DeviceBadge } from './ui'

export function GameCard({ game }: { game: Game }) {
  return (
    <Link to={`/games/${game.id}`} className="card card-hover group relative block overflow-hidden p-5">
      <div className="absolute -right-4 -top-4 text-7xl opacity-10 transition group-hover:opacity-25" aria-hidden>
        {DEVICE_ICON[game.deviceType]}
      </div>
      <p className="text-xs uppercase tracking-[0.3em] text-neon-cyan">{game.genre}</p>
      <h3 className="font-display mt-1 text-xl font-bold text-white">{game.title}</h3>
      <p className="mt-2 line-clamp-2 min-h-[3rem] text-violet-300/80">{game.description}</p>
      <div className="mt-3">
        <DeviceBadge type={game.deviceType} />
      </div>
    </Link>
  )
}

export function ZoneCard({ zone }: { zone: Zone }) {
  const total = Object.values(zone.stationCounts ?? {}).reduce((a, b) => a + b, 0)
  return (
    <Link to={`/zones/${zone.id}`} className="card card-hover block p-5">
      <p className="text-xs uppercase tracking-[0.3em] text-neon-pink">{zone.city}</p>
      <h3 className="font-display mt-1 text-xl font-bold text-white">{zone.name}</h3>
      <p className="mt-1 text-violet-300/80">{zone.address}</p>
      <div className="mt-3 flex flex-wrap gap-2">
        <span className="chip border-neon-lime/40 text-neon-lime">{total} stations</span>
        {Object.entries(zone.stationCounts ?? {}).map(([type, n]) => (
          <span key={type} className="chip border-line text-violet-200">
            {type} × {n}
          </span>
        ))}
      </div>
    </Link>
  )
}

export function SlotCard({ slot }: { slot: Slot }) {
  const prices = Object.values(slot.prices)
  const from = prices.length ? Math.min(...prices) : 0
  return (
    <Link to={`/slots/${slot.id}`} className="card card-hover block p-4">
      <p className="font-display text-lg font-bold text-neon-cyan">
        {formatTime(slot.startTime)} – {formatTime(slot.endTime)}
      </p>
      <p className="mt-1 text-white">{slot.zoneName}</p>
      <p className="text-sm text-violet-300/70">{slot.city}</p>
      <div className="mt-2 flex items-center justify-between">
        <span className="text-sm text-violet-300/80">{slot.stationCount} stations</span>
        <span className="font-semibold text-neon-lime">from {formatMoney(from)}</span>
      </div>
    </Link>
  )
}
