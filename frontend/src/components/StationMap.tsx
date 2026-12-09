import type { StationAvailability } from '../api/types'
import { mapSize } from '../lib/stations'

interface Props {
  stations: StationAvailability[]
  selected: ReadonlySet<number>
  onToggle: (id: number) => void
}

/** The floor plan: every station is a button placed on a grid. Only free stations can be picked. */
export function StationMap({ stations, selected, onToggle }: Props) {
  const { rows, cols } = mapSize(stations)
  const byCell = new Map(stations.map((s) => [`${s.gridRow}:${s.gridCol}`, s]))
  const cells = []
  for (let r = 1; r <= rows; r++) {
    for (let c = 1; c <= cols; c++) {
      const s = byCell.get(`${r}:${c}`)
      if (!s) {
        cells.push(<div key={`${r}:${c}`} aria-hidden className="min-h-[3.4rem]" />)
        continue
      }
      const isSelected = selected.has(s.stationId)
      const free = s.state === 'AVAILABLE'
      cells.push(
        <button
          key={s.stationId}
          type="button"
          className="station"
          data-state={s.state}
          data-tier={s.tier}
          data-selected={isSelected}
          disabled={!free}
          aria-pressed={isSelected}
          aria-label={`${s.label}, ${s.tier.toLowerCase()}, ${s.state.toLowerCase()}`}
          title={`${s.label} · ${s.tier} · ₹${s.price}`}
          onClick={() => onToggle(s.stationId)}
        >
          {s.label}
        </button>,
      )
    }
  }
  return (
    <div>
      <div className="relative mb-4 overflow-hidden rounded-lg border border-neon-cyan/40 py-1 text-center text-xs uppercase tracking-[0.5em] text-neon-cyan">
        ▼ Entrance ▼
      </div>
      <div className="grid gap-2" style={{ gridTemplateColumns: `repeat(${Math.max(cols, 1)}, minmax(0, 1fr))` }}>
        {cells}
      </div>
      <Legend />
    </div>
  )
}

function Legend() {
  const item = (cls: string, text: string) => (
    <span className="flex items-center gap-2">
      <span className={`inline-block h-3 w-3 rounded-sm border ${cls}`} />
      {text}
    </span>
  )
  return (
    <div className="mt-4 flex flex-wrap gap-x-5 gap-y-1 text-sm text-violet-300/80">
      {item('border-line bg-panel-2', 'Free')}
      {item('border-neon-amber/60', 'Premium')}
      {item('border-neon-lime bg-neon-lime/30', 'Your pick')}
      {item('border-neon-amber/50 bg-neon-amber/20', 'Held by someone')}
      {item('border-neon-pink/40 bg-neon-pink/10', 'Booked')}
    </div>
  )
}
