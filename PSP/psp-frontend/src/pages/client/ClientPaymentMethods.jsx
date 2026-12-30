import { useEffect, useState } from 'react'
import { api } from '../../api'

const NEEDS_CREDENTIALS = ['PAYPAL']

function statusOf(m) {
  if (!m.subscribed) return { text: 'Not Subscribed', cls: 'badge' }
  return m.active
    ? { text: 'Active', cls: 'badge ok' }
    : { text: 'Inactive', cls: 'badge off' }
}

function CredentialsPanel({ method, mode, onCancel, onDone }) {
  const [clientId, setClientId] = useState('')
  const [secret, setSecret] = useState('')
  const [error, setError] = useState('')
  const [loading, setLoading] = useState(false)

  async function onSubmit(e) {
    e.preventDefault()
    setError('')
    setLoading(true)
    const config = JSON.stringify({ clientId: clientId.trim(), secret: secret.trim() })
    try {
      if (mode === 'subscribe') {
        await api('/client/payment-methods', { method: 'POST', body: { code: method.code, config } })
      } else {
        await api(`/client/payment-methods/${method.code}/config`, { method: 'PUT', body: { config } })
      }
      onDone()
    } catch (err) {
      setError(err.message)
    } finally {
      setLoading(false)
    }
  }

  return (
    <form className="panel" onSubmit={onSubmit}>
      <h3>{method.name} credentials</h3>
      <p className="hint">
        Client ID and Secret of your PayPal REST app (developer.paypal.com → Apps &amp; Credentials).
        They are verified with PayPal, stored encrypted and cannot be viewed again.
      </p>
      <label>Client ID
        <input value={clientId} onChange={(e) => setClientId(e.target.value)} autoComplete="off" required />
      </label>
      <label>Secret
        <input type="password" value={secret} onChange={(e) => setSecret(e.target.value)}
          autoComplete="new-password" required />
      </label>
      {error && <p className="error">{error}</p>}
      <div className="row">
        <button disabled={loading}>{loading ? 'Verifying...' : mode === 'subscribe' ? 'Verify & Subscribe' : 'Verify & Save'}</button>
        <button type="button" className="link" onClick={onCancel}>Cancel</button>
      </div>
    </form>
  )
}

export default function ClientPaymentMethods() {
  const [methods, setMethods] = useState(null)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState('')
  const [reload, setReload] = useState(0)
  const [panel, setPanel] = useState(null)

  useEffect(() => {
    let cancelled = false
    api('/client/payment-methods')
      .then((data) => { if (!cancelled) setMethods(data) })
      .catch((err) => { if (!cancelled) setError(err.message) })
    return () => { cancelled = true }
  }, [reload])

  async function run(code, action) {
    setError('')
    setBusy(code)
    try {
      await action()
      setReload((r) => r + 1)
    } catch (err) {
      setError(err.message)
    } finally {
      setBusy('')
    }
  }

  const subscribe = (m) =>
    run(m.code, () => api('/client/payment-methods', { method: 'POST', body: { code: m.code } }))

  const toggle = (m) =>
    run(m.code, () =>
      api(`/client/payment-methods/${m.code}/active`, { method: 'PATCH', body: { active: !m.active } }))

  const activeCount = methods ? methods.filter((m) => m.subscribed && m.active).length : 0

  return (
    <>
      <h2>Payment Methods</h2>
      <p className="hint">
        Active payment methods: {activeCount}. At least one payment method must remain active.
      </p>

      {error && <p className="error">{error}</p>}
      {!methods && !error && <p>Loading...</p>}

      {methods && methods.length === 0 && <p>No payment methods are currently available.</p>}

      {methods && methods.length > 0 && (
        <table>
          <thead>
            <tr>
              <th>Payment Method</th>
              <th>Code</th>
              <th>Status</th>
              <th>Action</th>
            </tr>
          </thead>
          <tbody>
            {methods.map((m) => {
              const st = statusOf(m)
              const lastActive = m.subscribed && m.active && activeCount <= 1
              const needsCredentials = NEEDS_CREDENTIALS.includes(m.code)
              return (
                <tr key={m.code}>
                  <td>{m.name}</td>
                  <td><code>{m.code}</code></td>
                  <td>
                    <span className={st.cls}>{st.text}</span>
                    {m.subscribed && needsCredentials && (
                      <span className="hint"> {m.configured ? 'credentials saved' : 'credentials missing'}</span>
                    )}
                  </td>
                  <td>
                    {!m.subscribed && (
                      <button
                        disabled={busy === m.code}
                        onClick={() => needsCredentials
                          ? setPanel({ method: m, mode: 'subscribe' })
                          : subscribe(m)}
                      >
                        Subscribe
                      </button>
                    )}
                    {m.subscribed && (
                      <>
                        <button
                          disabled={busy === m.code || lastActive}
                          title={lastActive ? 'At least one payment method must remain active' : ''}
                          onClick={() => toggle(m)}
                        >
                          {m.active ? 'Deactivate' : 'Activate'}
                        </button>
                        {needsCredentials && (
                          <button style={{ marginLeft: 8 }} onClick={() => setPanel({ method: m, mode: 'update' })}>
                            Credentials
                          </button>
                        )}
                      </>
                    )}
                  </td>
                </tr>
              )
            })}
          </tbody>
        </table>
      )}
      {panel && (
        <CredentialsPanel
          key={`${panel.method.code}-${panel.mode}`}
          method={panel.method}
          mode={panel.mode}
          onCancel={() => setPanel(null)}
          onDone={() => { setPanel(null); setReload((r) => r + 1) }}
        />
      )}
    </>
  )
}