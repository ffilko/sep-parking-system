import { useEffect, useState } from 'react'
import { Link } from 'react-router-dom'
import { api } from '../../api'

export default function AdminClients() {
  const [clients, setClients] = useState(null)
  const [error, setError] = useState('')

  useEffect(() => {
    let cancelled = false
    api('/admin/clients')
      .then((data) => { if (!cancelled) setClients(data) })
      .catch((err) => { if (!cancelled) setError(err.message) })
    return () => { cancelled = true }
  }, [])

  return (
    <>
      <div className="row-between">
        <h2>Clients</h2>
        <Link className="btn" to="/admin/clients/new">+ New client</Link>
      </div>

      {error && <p className="error">{error}</p>}
      {!clients && !error && <p>Loading...</p>}

      {clients && clients.length === 0 && <p>No users.</p>}

      {clients && clients.length > 0 && (
        <table>
          <thead>
            <tr>
              <th>Name</th>
              <th>Username</th>
              <th>Merchant ID</th>
              <th>Status</th>
              <th>Created</th>
            </tr>
          </thead>
          <tbody>
            {clients.map((c) => (
              <tr key={c.id}>
                <td>{c.name}</td>
                <td>{c.username}</td>
                <td><code>{c.merchantId}</code></td>
                <td>
                  <span className={c.active ? 'badge ok' : 'badge off'}>
                    {c.active ? 'Activated' : 'Deactivated'}
                  </span>
                </td>
                <td>{new Date(c.createdAt).toLocaleString('sr-RS')}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </>
  )
}