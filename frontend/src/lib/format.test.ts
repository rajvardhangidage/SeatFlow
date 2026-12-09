import { describe, expect, it } from 'vitest'
import { dayKey, formatCountdown, formatMoney } from './format'

describe('format', () => {
  it('counts down as mm:ss and never goes below zero', () => {
    expect(formatCountdown(600_000)).toBe('10:00')
    expect(formatCountdown(61_000)).toBe('01:01')
    expect(formatCountdown(999)).toBe('00:01')
    expect(formatCountdown(-5000)).toBe('00:00')
  })

  it('formats rupees without decimals', () => {
    expect(formatMoney(1500)).toContain('1,500')
  })

  it('gives the same day key for times on the same local day', () => {
    expect(dayKey('2030-05-01T09:00:00')).toBe(dayKey('2030-05-01T21:30:00'))
    expect(dayKey('2030-05-01T09:00:00')).not.toBe(dayKey('2030-05-02T09:00:00'))
  })
})
