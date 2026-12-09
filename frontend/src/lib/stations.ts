import type { StationAvailability } from '../api/types'

export interface MapSize {
  rows: number
  cols: number
}

export function mapSize(stations: StationAvailability[]): MapSize {
  return {
    rows: stations.reduce((m, s) => Math.max(m, s.gridRow), 0),
    cols: stations.reduce((m, s) => Math.max(m, s.gridCol), 0),
  }
}

export function totalFor(stations: StationAvailability[], selected: ReadonlySet<number>): number {
  return stations.filter((s) => selected.has(s.stationId)).reduce((sum, s) => sum + s.price, 0)
}

/** Adds or removes a station. Returns the same set when the limit stops an add. */
export function toggleStation(selected: ReadonlySet<number>, id: number, max: number): Set<number> {
  const next = new Set(selected)
  if (next.has(id)) {
    next.delete(id)
  } else if (next.size < max) {
    next.add(id)
  }
  return next
}

/** Forgets selected stations that are no longer free (someone else took them while we were looking). */
export function dropUnavailable(selected: ReadonlySet<number>, stations: StationAvailability[]): Set<number> {
  const free = new Set(stations.filter((s) => s.state === 'AVAILABLE').map((s) => s.stationId))
  return new Set([...selected].filter((id) => free.has(id)))
}
