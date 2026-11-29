import { useEffect, useState } from 'react'
import { api } from '../../api'

function statusOf(m) {
  if (!m.subscribed) return { text: 'Not Subscribed', cls: 'badge' }
  return m.active
    ? { text: 'Active', cls: 'badge ok' }
    : { text: 'Inactive', cls: 'badge off' }
}

export default function ClientPaymentMethods() {
  const [methods, setMethods] = useState(null)
  const [error, setError] = useState('')
  const [busy, setBusy] = useState('')
  const [reload, setReload] = useState(0)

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
              return (
                <tr key={m.code}>
                  <td>{m.name}</td>
                  <td><code>{m.code}</code></td>
                  <td><span className={st.cls}>{st.text}</span></td>
                  <td>
                    {!m.subscribed && (
                      <button disabled={busy === m.code} onClick={() => subscribe(m)}>
                        Subscribe
                      </button>
                    )}
                    {m.subscribed && (
                      <button
                        disabled={busy === m.code || lastActive}
                        title={lastActive ? 'At least one payment method must remain active' : ''}
                        onClick={() => toggle(m)}
                      >
                        {m.active ? 'Deactivate' : 'Activate'}
                      </button>
                    )}
                  </td>
                </tr>
              )
            })}
          </tbody>
        </table>
      )}
    </>
  )
}