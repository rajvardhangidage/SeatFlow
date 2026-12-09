import { Link } from 'react-router-dom'

export default function NotFound() {
  return (
    <div className="page text-center">
      <p className="font-display text-7xl font-black neon-text">404</p>
      <p className="mt-3 text-xl text-violet-200">This level does not exist.</p>
      <Link to="/" className="btn-primary mt-6">Back to home</Link>
    </div>
  )
}
