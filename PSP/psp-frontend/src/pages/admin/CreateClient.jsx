import { useState } from 'react'
import { Link } from 'react-router-dom'
import { api } from '../../api'
import CredentialsBox from '../../components/CredentialsBox.jsx'

const emptyForm = {
  name: '',
  username: '',
  successUrl: '',
  failedUrl: '',
  errorUrl: '',
  notificationUrl: '',
}

export default function CreateClient() {
  const [form, setForm] = useState(emptyForm)
  const [error, setError] = useState('')
  const [loading, setLoading] = useState(false)
  const [created, setCreated] = useState(null)

  const set = (field) => (e) => setForm({ ...form, [field]: e.target.value })

  async function onSubmit(e) {
    e.preventDefault()
    setError('')
    setLoading(true)

    const body = {}
    for (const [key, value] of Object.entries(form)) {
      const v = value.trim()
      if (v) body[key] = v
    }

    try {
      setCreated(await api('/admin/clients', { method: 'POST', body }))
    } catch (err) {
      setError(err.message)
    } finally {
      setLoading(false)
    }
  }

  if (created) {
    return (
      <>
        <h2>Client created: {created.name}</h2>
        <CredentialsBox
          items={[
            { label: 'Username', value: created.username },
            { label: 'Temporary Password', value: created.temporaryPassword },
            { label: 'Merchant ID', value: created.merchantId },
            { label: 'API Key', value: created.apiKey },
            { label: 'Callback Secret', value: created.callbackSecret },
          ]}
        />
        <p>The client will be required to change their password upon first login.</p>
        <Link className="btn" to="/admin/clients">Back to Clients</Link>
      </>
    )
  }

  return (
    <>
      <h2>New Client</h2>
      <form className="panel" onSubmit={onSubmit}>
        <label>Client Name
          <input value={form.name} onChange={set('name')} maxLength={150} required />
        </label>
        <label>Login Username (minimum 3 characters)
          <input value={form.username} onChange={set('username')} minLength={3} maxLength={100} required />
        </label>

        <p className="hint">URLs are optional and must start with https://</p>
        <label>Success URL
          <input value={form.successUrl} onChange={set('successUrl')} placeholder="https://..." />
        </label>
        <label>Failed URL
          <input value={form.failedUrl} onChange={set('failedUrl')} placeholder="https://..." />
        </label>
        <label>Error URL
          <input value={form.errorUrl} onChange={set('errorUrl')} placeholder="https://..." />
        </label>
        <label>Notification URL (transaction status callback)
          <input value={form.notificationUrl} onChange={set('notificationUrl')}
                 placeholder="https://localhost:8444/api/parking-orders/payment-callback" />
        </label>

        {error && <p className="error">{error}</p>}
        <div className="row">
          <button disabled={loading}>
            {loading ? 'Creating...' : 'Create Client'}
          </button>
          <Link to="/admin/clients">Cancel</Link>
        </div>
      </form>
    </>
  )
}