import { NavLink, Outlet } from 'react-router-dom'
import { PageTitle } from '../../components/ui'

const tab = ({ isActive }: { isActive: boolean }) => (isActive ? 'btn-primary' : 'btn-ghost')

export default function AdminLayout() {
  return (
    <div className="page">
      <PageTitle kicker="Control room" title="Admin" />
      <nav className="mb-6 flex flex-wrap gap-2" aria-label="Admin">
        <NavLink end to="/admin" className={tab}>Zones & stations</NavLink>
        <NavLink to="/admin/games" className={tab}>Games</NavLink>
        <NavLink to="/admin/slots" className={tab}>Slots</NavLink>
        <NavLink to="/admin/bookings" className={tab}>Bookings</NavLink>
      </nav>
      <Outlet />
    </div>
  )
}
