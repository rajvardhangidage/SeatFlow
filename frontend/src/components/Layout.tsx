import { Link, NavLink, Outlet, useNavigate } from 'react-router-dom'
import { useAuth } from '../auth/AuthContext'

const navClass = ({ isActive }: { isActive: boolean }) =>
  `rounded-md px-3 py-1.5 text-sm font-semibold uppercase tracking-widest transition ${
    isActive ? 'bg-neon-violet/20 text-neon-cyan' : 'text-violet-200 hover:text-neon-cyan'
  }`

export function Layout() {
  const { user, isAdmin, logout, loading } = useAuth()
  const navigate = useNavigate()
  return (
    <div className="flex min-h-screen flex-col">
      <header className="sticky top-0 z-20 border-b border-line bg-void/80 backdrop-blur">
        <div className="mx-auto flex max-w-6xl flex-wrap items-center gap-3 px-4 py-3">
          <Link to="/" className="font-display text-xl font-black tracking-widest">
            <span className="neon-text">SEAT</span>
            <span className="text-white">FLOW</span>
          </Link>
          <nav className="ml-4 flex flex-wrap items-center gap-1" aria-label="Main">
            <NavLink to="/games" className={navClass}>Games</NavLink>
            <NavLink to="/zones" className={navClass}>Zones</NavLink>
            {user && <NavLink to="/bookings" className={navClass}>My bookings</NavLink>}
            {isAdmin && <NavLink to="/admin" className={navClass}>Admin</NavLink>}
          </nav>
          <div className="ml-auto flex items-center gap-3">
            {loading ? null : user ? (
              <>
                <span className="hidden text-sm text-violet-200 sm:inline">
                  <span aria-hidden>👾</span> {user.displayName}
                </span>
                <button
                  className="btn-ghost !px-3 !py-1 text-sm"
                  onClick={async () => {
                    await logout()
                    navigate('/')
                  }}
                >
                  Log out
                </button>
              </>
            ) : (
              <>
                <Link to="/login" className="btn-ghost !px-3 !py-1 text-sm">Log in</Link>
                <Link to="/register" className="btn-primary !px-3 !py-1 text-sm">Join</Link>
              </>
            )}
          </div>
        </div>
      </header>
      <main className="flex-1">
        <Outlet />
      </main>
      <footer className="border-t border-line py-6 text-center text-sm text-violet-300/60">
        SeatFlow · one station, one gamer, one hour · payments are a demo mock
      </footer>
    </div>
  )
}
