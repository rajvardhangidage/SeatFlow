import { Route, Routes } from 'react-router-dom'
import { Layout } from './components/Layout'
import { RequireAuth } from './components/Guards'
import Home from './pages/Home'
import Games from './pages/Games'
import GameDetail from './pages/GameDetail'
import Zones from './pages/Zones'
import ZoneDetail from './pages/ZoneDetail'
import SlotPicker from './pages/SlotPicker'
import Checkout from './pages/Checkout'
import MyBookings from './pages/MyBookings'
import { Login, Register } from './pages/AuthPages'
import NotFound from './pages/NotFound'
import AdminLayout from './pages/admin/AdminLayout'
import AdminZones from './pages/admin/AdminZones'
import AdminGames from './pages/admin/AdminGames'
import AdminSlots from './pages/admin/AdminSlots'
import AdminBookings from './pages/admin/AdminBookings'

export default function App() {
  return (
    <Routes>
      <Route element={<Layout />}>
        <Route index element={<Home />} />
        <Route path="games" element={<Games />} />
        <Route path="games/:id" element={<GameDetail />} />
        <Route path="zones" element={<Zones />} />
        <Route path="zones/:id" element={<ZoneDetail />} />
        <Route path="slots/:id" element={<SlotPicker />} />
        <Route path="login" element={<Login />} />
        <Route path="register" element={<Register />} />
        <Route path="checkout/:id" element={<RequireAuth><Checkout /></RequireAuth>} />
        <Route path="bookings" element={<RequireAuth><MyBookings /></RequireAuth>} />
        <Route path="admin" element={<RequireAuth admin><AdminLayout /></RequireAuth>}>
          <Route index element={<AdminZones />} />
          <Route path="games" element={<AdminGames />} />
          <Route path="slots" element={<AdminSlots />} />
          <Route path="bookings" element={<AdminBookings />} />
        </Route>
        <Route path="*" element={<NotFound />} />
      </Route>
    </Routes>
  )
}
