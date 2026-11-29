import { Navigate, Route, Routes } from 'react-router-dom'
import Layout from '../components/Layout.jsx'
import AdminClients from './admin/AdminClients.jsx'
import CreateClient from './admin/CreateClient.jsx'
import AuditLog from './admin/AuditLog.jsx'

const links = [
    { to: '/admin/clients', label: 'Clients' },
    { to: '/admin/audit', label: 'Audit log' },
]

export default function AdminHome() {
  return (
    <Layout title="Administration" links={links}>
      <Routes>
        <Route path="clients" element={<AdminClients />} />
        <Route path="clients/new" element={<CreateClient />} />
        <Route path="audit" element={<AuditLog />} />
        <Route path="*" element={<Navigate to="/admin/clients" replace />} />
      </Routes>
    </Layout>
  )
}