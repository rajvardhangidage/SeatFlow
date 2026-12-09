import { useParams } from 'react-router-dom'
import { catalogApi } from '../api/endpoints'
import { SlotCard } from '../components/Cards'
import { Empty, ErrorBox, PageTitle, Spinner } from '../components/ui'
import { formatDayLabel } from '../lib/format'
import { useAsync } from '../lib/useAsync'

export default function ZoneDetail() {
  const id = Number(useParams().id)
  const zone = useAsync(() => catalogApi.zone(id), [id])
  const slots = useAsync(() => catalogApi.slots({ zoneId: id }), [id])

  if (zone.loading) return <Spinner />
  if (zone.error || !zone.data) return <div className="page"><ErrorBox message={zone.error ?? 'Zone not found'} /></div>
  const upcoming = (slots.data ?? []).slice(0, 12)

  return (
    <div className="page">
      <PageTitle kicker={zone.data.city} title={zone.data.name} />
      <p className="text-lg text-violet-200/90">{zone.data.address}</p>
      <p className="mb-6 mt-2 max-w-3xl text-violet-300/80">{zone.data.description}</p>
      <h2 className="font-display mb-3 text-xl font-bold text-white">Next slots</h2>
      {slots.loading && <Spinner />}
      {slots.data && upcoming.length === 0 && <Empty title="No open slots" />}
      <div className="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
        {upcoming.map((s) => (
          <div key={s.id}>
            <p className="mb-1 text-sm text-neon-pink">{formatDayLabel(s.startTime)} · {s.gameTitle}</p>
            <SlotCard slot={s} />
          </div>
        ))}
      </div>
    </div>
  )
}
