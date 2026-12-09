import { Link } from 'react-router-dom'
import { catalogApi } from '../api/endpoints'
import { GameCard, ZoneCard } from '../components/Cards'
import { Spinner } from '../components/ui'
import { DEVICE_ICON, DEVICE_LABEL } from '../lib/format'
import { useAsync } from '../lib/useAsync'
import { DEVICE_TYPES } from '../api/types'

export default function Home() {
  const games = useAsync(() => catalogApi.games(), [])
  const zones = useAsync(() => catalogApi.zones(), [])
  return (
    <div>
      <section className="relative overflow-hidden border-b border-line">
        <div className="page scanlines relative py-20 text-center md:py-28">
          <p className="text-sm uppercase tracking-[0.5em] text-neon-cyan">Insert coin to continue</p>
          <h1 className="font-display mt-4 text-5xl font-black leading-tight text-white md:text-7xl">
            Lock your <span className="neon-text">station</span>.
            <br />
            Own the hour.
          </h1>
          <p className="mx-auto mt-6 max-w-2xl text-xl text-violet-200/90">
            Pick a zone, pick a game, pick the exact PC, console or VR rig on the floor plan. We hold it for you while you pay.
          </p>
          <div className="mt-8 flex flex-wrap justify-center gap-4">
            <Link to="/games" className="btn-primary text-lg">Browse games</Link>
            <Link to="/zones" className="btn-ghost text-lg">Find a zone</Link>
          </div>
          <div className="mt-12 flex flex-wrap justify-center gap-4">
            {DEVICE_TYPES.map((t) => (
              <Link key={t} to={`/games?type=${t}`} className="card card-hover flex items-center gap-3 px-5 py-3">
                <span className="text-3xl" aria-hidden>{DEVICE_ICON[t]}</span>
                <span className="font-display text-sm uppercase tracking-widest text-violet-100">{DEVICE_LABEL[t]}</span>
              </Link>
            ))}
          </div>
        </div>
      </section>

      <section className="page">
        <h2 className="font-display mb-4 text-2xl font-bold text-white">Now playing</h2>
        {games.loading ? <Spinner /> : (
          <div className="grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
            {(games.data ?? []).slice(0, 6).map((g) => <GameCard key={g.id} game={g} />)}
          </div>
        )}
      </section>

      <section className="page pt-0">
        <h2 className="font-display mb-4 text-2xl font-bold text-white">Zones near you</h2>
        {zones.loading ? <Spinner /> : (
          <div className="grid gap-4 sm:grid-cols-2">
            {(zones.data ?? []).map((z) => <ZoneCard key={z.id} zone={z} />)}
          </div>
        )}
      </section>

      <section className="page pt-0">
        <div className="grid gap-4 md:grid-cols-3">
          {[
            ['1', 'Choose a slot', 'One-hour sessions. Pick the day, the game and the zone.'],
            ['2', 'Pick your stations', 'Tap them on the live floor plan. Bring friends: up to 10 at once.'],
            ['3', 'Pay in 10 minutes', 'Your stations are held while you pay. Miss the timer and they go back on the floor.'],
          ].map(([n, t, d]) => (
            <div key={n} className="card p-5">
              <p className="font-display text-4xl font-black text-neon-violet">{n}</p>
              <h3 className="font-display mt-2 text-lg font-bold text-white">{t}</h3>
              <p className="mt-1 text-violet-300/80">{d}</p>
            </div>
          ))}
        </div>
      </section>
    </div>
  )
}
