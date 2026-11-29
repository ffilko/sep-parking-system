import { Navigate, Route, Routes } from 'react-router-dom'
import { useAuth } from './auth/AuthContext.jsx'
import RequireAuth from './auth/RequireAuth.jsx'
import Login from './pages/Login.jsx'
import ChangePassword from './pages/ChangePassword.jsx'
import MfaSetup from './pages/MfaSetup.jsx'
import AdminHome from './pages/AdminHome.jsx'
import ClientHome from './pages/ClientHome.jsx'
import PayPage from './pages/PayPage.jsx'

function Home() {
  const { user } = useAuth()
  if (!user) return <Navigate to="/login" replace />
  return <Navigate to={user.role === 'SUPER_ADMIN' ? '/admin' : '/client'} replace />
}

export default function App() {

  return (
    <Routes>
      <Route path="/" element={<Home />}/>
      <Route path="/login" element={<Login />}/>
      <Route path="/change-password" element={<RequireAuth><ChangePassword /></RequireAuth>} />
      <Route path="/mfa-setup" element={<RequireAuth><MfaSetup /></RequireAuth>} />
      <Route path="/admin/*" element={<RequireAuth role="SUPER_ADMIN"><AdminHome /></RequireAuth>} />
      <Route path="/client/*" element={<RequireAuth role="CLIENT"><ClientHome /></RequireAuth>} />
      <Route path="*" element={<Navigate to="/" replace />} />
      <Route path="/pay/:transactionId" element={<PayPage />} />
    </Routes>
  )
}

