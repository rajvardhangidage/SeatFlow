import { useMemo, useState } from 'react'
import { useParams } from 'react-router-dom'
import { catalogApi } from '../api/endpoints'
import { SlotCard } from '../components/Cards'
import { DeviceBadge, Empty, ErrorBox, PageTitle, Spinner } from '../components/ui'
import { dayKey, formatDayLabel } from '../lib/format'
import { useAsync } from '../lib/useAsync'

export default function GameDetail() {
  const id = Number(useParams().id)
  const game = useAsync(() => catalogApi.game(id), [id])
  const slots = useAsync(() => catalogApi.slots({ gameId: id }), [id])
  const [picked, setPicked] = useState<string | null>(null)

  const days = useMemo(() => {
    const map = new Map<string, { label: string; slots: NonNullable<typeof slots.data> }>()
    for (const s of slots.data ?? []) {
      const key = dayKey(s.startTime)
      if (!map.has(key)) map.set(key, { label: formatDayLabel(s.startTime), slots: [] })
      map.get(key)!.slots.push(s)
    }
    return [...map.entries()].sort(([a], [b]) => a.localeCompare(b))
  }, [slots.data])

  const activeKey = picked && days.some(([k]) => k === picked) ? picked : days[0]?.[0]
  const active = days.find(([k]) => k === activeKey)?.[1]

  if (game.loading) return <Spinner />
  if (game.error || !game.data) return <div className="page"><ErrorBox message={game.error ?? 'Game not found'} /></div>

  return (
    <div className="page">
      <PageTitle kicker={game.data.genre} title={game.data.title}>
        <DeviceBadge type={game.data.deviceType} />
      </PageTitle>
      <p className="mb-8 max-w-3xl text-lg text-violet-200/90">{game.data.description}</p>

      <h2 className="font-display mb-3 text-xl font-bold text-white">Pick a slot</h2>
      {slots.loading && <Spinner />}
      {slots.error && <ErrorBox message={slots.error} onRetry={slots.reload} />}
      {slots.data && days.length === 0 && <Empty title="No open slots" hint="Check back soon, new slots are added every day." />}
      {days.length > 0 && (
        <>
          <div className="mb-4 flex flex-wrap gap-2" role="tablist" aria-label="Days">
            {days.map(([key, d]) => (
              <button key={key} role="tab" aria-selected={key === activeKey}
                className={key === activeKey ? 'btn-primary' : 'btn-ghost'} onClick={() => setPicked(key)}>
                {d.label}
              </button>
            ))}
          </div>
          <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
            {active?.slots.map((s) => <SlotCard key={s.id} slot={s} />)}
          </div>
        </>
      )}
    </div>
  )
}
