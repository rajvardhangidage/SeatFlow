import { render, screen } from '@testing-library/react'
import userEvent from '@testing-library/user-event'
import { describe, expect, it, vi } from 'vitest'
import type { StationAvailability } from '../api/types'
import { StationMap } from './StationMap'

const stations: StationAvailability[] = [
  { stationId: 1, label: 'PC-01', tier: 'STANDARD', gridRow: 1, gridCol: 1, price: 150, state: 'AVAILABLE' },
  { stationId: 2, label: 'PC-02', tier: 'PREMIUM', gridRow: 1, gridCol: 2, price: 250, state: 'HELD' },
  { stationId: 3, label: 'PC-03', tier: 'STANDARD', gridRow: 1, gridCol: 3, price: 150, state: 'BOOKED' },
]

describe('StationMap', () => {
  it('lets you pick a free station', async () => {
    const onToggle = vi.fn()
    render(<StationMap stations={stations} selected={new Set()} onToggle={onToggle} />)
    await userEvent.click(screen.getByRole('button', { name: /PC-01/ }))
    expect(onToggle).toHaveBeenCalledWith(1)
  })

  it('disables held and booked stations', () => {
    render(<StationMap stations={stations} selected={new Set()} onToggle={() => {}} />)
    expect(screen.getByRole('button', { name: /PC-02/ })).toBeDisabled()
    expect(screen.getByRole('button', { name: /PC-03/ })).toBeDisabled()
  })

  it('marks selected stations as pressed', () => {
    render(<StationMap stations={stations} selected={new Set([1])} onToggle={() => {}} />)
    expect(screen.getByRole('button', { name: /PC-01/ })).toHaveAttribute('aria-pressed', 'true')
  })
})
