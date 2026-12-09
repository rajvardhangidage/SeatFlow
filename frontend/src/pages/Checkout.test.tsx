import { act, render, screen } from '@testing-library/react'
import { MemoryRouter, Route, Routes } from 'react-router-dom'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import type { Booking } from '../api/types'
import Checkout from './Checkout'

const one = vi.fn()
vi.mock('../api/endpoints', () => ({ bookingApi: { one: (...a: unknown[]) => one(...a), pay: vi.fn(), cancel: vi.fn() } }))

function booking(status: Booking['status'], extra: Partial<Booking> = {}): Booking {
  return {
    id: 5, userId: 1, status,
    slot: { slotId: 9, zoneId: 1, zoneName: 'Neon Arena', gameId: 2, gameTitle: 'Valorant', deviceType: 'PC', startTime: '2030-01-02T18:00:00Z', endTime: '2030-01-02T19:00:00Z' },
    stations: [{ stationId: 1, label: 'PC-1', tier: 'STANDARD', price: 100 }],
    totalAmount: 100, holdExpiresAt: '2030-01-02T17:00:00Z', ticketCode: null, refundStatus: null, cancelReason: null,
    createdAt: '2030-01-02T16:00:00Z', ...extra,
  } as Booking
}

function renderPage() {
  return render(
    <MemoryRouter initialEntries={['/checkout/5']}>
      <Routes><Route path="/checkout/:id" element={<Checkout />} /></Routes>
    </MemoryRouter>,
  )
}

describe('Checkout while the payment is being processed', () => {
  beforeEach(() => { vi.useFakeTimers({ shouldAdvanceTime: true }) })
  afterEach(() => { vi.useRealTimers(); one.mockReset() })

  it('keeps asking the server and shows the ticket once the booking is confirmed', async () => {
    one.mockResolvedValueOnce(booking('PAYMENT_PROCESSING'))      // first page load
      .mockResolvedValueOnce(booking('PAYMENT_PROCESSING'))       // first poll: not yet
      .mockResolvedValue(booking('CONFIRMED', { ticketCode: 'SF-ABC123' }))

    renderPage()
    expect(await screen.findByText(/Processing your payment/)).toBeInTheDocument()

    await act(async () => { await vi.advanceTimersByTimeAsync(1600) })
    expect(screen.getByText(/Processing your payment/)).toBeInTheDocument()

    await act(async () => { await vi.advanceTimersByTimeAsync(1600) })
    expect(await screen.findByText('SF-ABC123')).toBeInTheDocument()
    expect(screen.queryByText(/Processing your payment/)).not.toBeInTheDocument()
  })

  it('tells the user to stop waiting (and not pay again) after a minute', async () => {
    one.mockResolvedValue(booking('PAYMENT_PROCESSING'))

    renderPage()
    expect(await screen.findByText(/Processing your payment/)).toBeInTheDocument()
    await act(async () => { await vi.advanceTimersByTimeAsync(63_000) })

    expect(await screen.findByText(/taking longer than usual/)).toBeInTheDocument()
  })

  it('does not poll when nothing is being processed', async () => {
    one.mockResolvedValue(booking('CONFIRMED', { ticketCode: 'SF-DONE' }))

    renderPage()
    expect(await screen.findByText('SF-DONE')).toBeInTheDocument()
    await act(async () => { await vi.advanceTimersByTimeAsync(5000) })

    expect(one).toHaveBeenCalledTimes(1)
  })
})
