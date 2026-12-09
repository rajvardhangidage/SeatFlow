import { useSearchParams } from 'react-router-dom'
import { DEVICE_TYPES, type DeviceType } from '../api/types'
import { catalogApi } from '../api/endpoints'
import { GameCard } from '../components/Cards'
import { Empty, ErrorBox, PageTitle, Spinner } from '../components/ui'
import { DEVICE_ICON, DEVICE_LABEL } from '../lib/format'
import { useAsync } from '../lib/useAsync'

export default function Games() {
  const [params, setParams] = useSearchParams()
  const raw = params.get('type')
  const type = DEVICE_TYPES.includes(raw as DeviceType) ? (raw as DeviceType) : undefined
  const games = useAsync(() => catalogApi.games(type), [type])

  return (
    <div className="page">
      <PageTitle kicker="Library" title="Games" />
      <div className="mb-6 flex flex-wrap gap-2" role="group" aria-label="Filter by device">
        <button className={type ? 'btn-ghost' : 'btn-primary'} onClick={() => setParams({})}>All</button>
        {DEVICE_TYPES.map((t) => (
          <button key={t} className={type === t ? 'btn-primary' : 'btn-ghost'} onClick={() => setParams({ type: t })}>
            {DEVICE_ICON[t]} {DEVICE_LABEL[t]}
          </button>
        ))}
      </div>
      {games.loading && <Spinner />}
      {games.error && <ErrorBox message={games.error} onRetry={games.reload} />}
      {games.data && games.data.length === 0 && <Empty title="No games here yet" hint="Try another device type." />}
      <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
        {games.data?.map((g) => <GameCard key={g.id} game={g} />)}
      </div>
    </div>
  )
}
