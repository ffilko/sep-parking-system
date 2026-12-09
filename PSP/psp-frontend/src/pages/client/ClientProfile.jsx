
import { useEffect, useState } from 'react'
import { api } from '../../api'
import BankAccountForm from './BankAccountForm.jsx'

const FIELDS = [
  { key: 'successUrl', label: 'Success URL' },
  { key: 'failedUrl', label: 'Failed URL' },
  { key: 'errorUrl', label: 'Error URL' },
  { key: 'notificationUrl', label: 'Notification URL (transaction status callback)' },
]

function ProfileForm({ client }) {
  const [form, setForm] = useState({
    successUrl: client.successUrl ?? '',
    failedUrl: client.failedUrl ?? '',
    errorUrl: client.errorUrl ?? '',
    notificationUrl: client.notificationUrl ?? '',
  })
  const [message, setMessage] = useState('')
  const [error, setError] = useState('')
  const [loading, setLoading] = useState(false)

  const set = (key) => (e) => setForm({ ...form, [key]: e.target.value })

  async function onSubmit(e) {
    e.preventDefault()
    setError('')
    setMessage('')
    setLoading(true)

    const body = {}
    for (const f of FIELDS) body[f.key] = form[f.key].trim() || null

    try {
      await api('/client/me', { method: 'PUT', body })
      setMessage('Changes saved successfully.')
    } catch (err) {
      setError(err.message)
    } finally {
      setLoading(false)
    }
  }

  return (
    <form className="panel" onSubmit={onSubmit}>
      <p className="hint">URLs are optional and must start with https://</p>
      {FIELDS.map((f) => (
        <label key={f.key}>{f.label}
          <input value={form[f.key]} onChange={set(f.key)} placeholder="https://..." />
        </label>
      ))}
      {error && <p className="error">{error}</p>}
      {message && <p className="success">{message}</p>}
      <div className="row">
        <button disabled={loading}>
          {loading ? 'Saving...' : 'Save Changes'}
        </button>
      </div>
    </form>
  )
}

export default function ClientProfile() {
  const [client, setClient] = useState(null)
  const [error, setError] = useState('')

  useEffect(() => {
    let cancelled = false
    api('/client/me')
      .then((data) => { if (!cancelled) setClient(data) })
      .catch((err) => { if (!cancelled) setError(err.message) })
    return () => { cancelled = true }
  }, [])

  return (
    <>
      <h2>My Profile</h2>
      {error && <p className="error">{error}</p>}
      {!client && !error && <p>Loading...</p>}
      {client && (
        <>
          <table className="kv">
            <tbody>
              <tr><th>Client Name</th><td>{client.name}</td></tr>
              <tr><th>Username</th><td>{client.username}</td></tr>
              <tr><th>Merchant ID</th><td><code>{client.merchantId}</code></td></tr>
              <tr><th>Status</th><td>{client.active ? 'Active' : 'Inactive'}</td></tr>
              <tr>
                <th>Bank Account</th>
                <td>
                  <code>{client.bankAccountMasker ?? 'Not configured'}</code>
                </td>
              </tr>
            </tbody>
          </table>

          <h3>Callback URLs</h3>
          <ProfileForm client={client} />

          <BankAccountForm onSaved={setClient} />
        </>
      )}
    </>
  )
}
