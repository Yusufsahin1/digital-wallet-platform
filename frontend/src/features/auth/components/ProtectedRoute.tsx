import { Navigate, Outlet } from 'react-router'
import { useAuth } from '../hooks/useAuth'

export function ProtectedRoute() {
  const { session } = useAuth()
  return session.status === 'authenticated' ? <Outlet /> : <Navigate to="/login" replace />
}
