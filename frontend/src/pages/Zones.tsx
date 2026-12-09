import { catalogApi } from '../api/endpoints'
import { ZoneCard } from '../components/Cards'
import { Empty, ErrorBox, PageTitle, Spinner } from '../components/ui'
import { useAsync } from '../lib/useAsync'

export default function Zones() {
  const zones = useAsync(() => catalogApi.zones(), [])
  return (
    <div className="page">
      <PageTitle kicker="Locations" title="Gaming zones" />
      {zones.loading && <Spinner />}
      {zones.error && <ErrorBox message={zones.error} onRetry={zones.reload} />}
      {zones.data?.length === 0 && <Empty title="No zones yet" />}
      <div className="grid gap-4 sm:grid-cols-2">{zones.data?.map((z) => <ZoneCard key={z.id} zone={z} />)}</div>
    </div>
  )
}
