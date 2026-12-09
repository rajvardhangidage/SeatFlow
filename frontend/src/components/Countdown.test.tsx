import { act, render, screen } from '@testing-library/react'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { Countdown } from './ui'

describe('Countdown', () => {
  beforeEach(() => vi.useFakeTimers())
  afterEach(() => vi.useRealTimers())

  it('shows the time left and calls onDone once it reaches zero', () => {
    let now = 0
    const onDone = vi.fn()
    render(<Countdown until={new Date(3000).toISOString()} now={() => now} onDone={onDone} />)
    expect(screen.getByLabelText('Time left to pay')).toHaveTextContent('00:03')
    expect(onDone).not.toHaveBeenCalled()

    now = 3500
    act(() => { vi.advanceTimersByTime(600) })
    expect(screen.getByLabelText('Time left to pay')).toHaveTextContent('00:00')
    expect(onDone).toHaveBeenCalledTimes(1)
  })
})
