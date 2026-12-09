import { describe, expect, it } from 'vitest'
import type { StationAvailability } from '../api/types'
import { dropUnavailable, mapSize, toggleStation, totalFor } from './stations'

const st = (id: number, row: number, col: number, state: StationAvailability['state'] = 'AVAILABLE', price = 100): StationAvailability => ({
  stationId: id, label: `PC-${id}`, tier: 'STANDARD', gridRow: row, gridCol: col, price, state,
})

describe('station helpers', () => {
  const stations = [st(1, 1, 1), st(2, 1, 2, 'HELD'), st(3, 2, 3, 'AVAILABLE', 250)]

  it('measures the grid', () => {
    expect(mapSize(stations)).toEqual({ rows: 2, cols: 3 })
    expect(mapSize([])).toEqual({ rows: 0, cols: 0 })
  })

  it('adds the prices of the selected stations', () => {
    expect(totalFor(stations, new Set([1, 3]))).toBe(350)
  })

  it('toggles a station on and off', () => {
    const on = toggleStation(new Set(), 1, 2)
    expect([...on]).toEqual([1])
    expect(toggleStation(on, 1, 2).size).toBe(0)
  })

  it('does not go past the limit', () => {
    expect(toggleStation(new Set([1, 3]), 5, 2).size).toBe(2)
  })

  it('forgets picks that someone else took', () => {
    expect([...dropUnavailable(new Set([1, 2]), stations)]).toEqual([1])
  })
})
