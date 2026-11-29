import { Navigate, Route, Routes } from 'react-router-dom'
import Layout from '../components/Layout.jsx'
import ClientPaymentMethods from './client/ClientPaymentMethods.jsx'
import ClientProfile from './client/ClientProfile.jsx'

const links = [
  { to: '/client/payment-methods', label: 'Payment methods' },
  { to: '/client/profile', label: 'My profile' },
]

export default function ClientHome() {
  return (
    <Layout title="Cllient portal" links={links}>
      <Routes>
        <Route path="payment-methods" element={<ClientPaymentMethods />} />
        <Route path="profile" element={<ClientProfile />} />
        <Route path="*" element={<Navigate to="/client/payment-methods" replace />} />
      </Routes>
    </Layout>
  )
}