import { Navigate, useLocation } from 'react-router-dom'
import { useAuth } from './AuthContext.jsx'

export default function RequireAuth({ role, children}) {
    const { user } = useAuth()
    const { pathname } = useLocation()

    if(!user) return <Navigate to="/login" replace/>

    if(user.mustChangePassword && pathname !== '/change-password') {
        return <Navigate to="/change-password" replace/>
    }
    if(!user.mustChangePassword && user.mfaSetupRequired && pathname !== '/mfa-setup') {
        return <Navigate to='/mfa-setup' replace />
    }
    if(role && user.role !== role) return <Navigate to="/" replace />

    return children
}