import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { api } from '../api'
import { useAuth } from '../auth/AuthContext.jsx'

export default function MfaSetup() {
  const { applyToken, logout } = useAuth()
  const navigate = useNavigate()
  const [data, setData] = useState(null)
  const [code, setCode] = useState('')
  const [error, setError] = useState('')

  async function start() {
    setError('')
    try {
      setData(await api('/auth/mfa/setup', { method: 'POST' }))
    } catch (err) {
      setError(err.message)
    }
  }

  async function confirm(e) {
    e.preventDefault()
    setError('')
    try {
      const res = await api('/auth/mfa/enable', { method: 'POST', body: { code } })
      applyToken(res.token)
      navigate('/')
    } catch (err) {
      setError(err.message)
    }
  }

  return (
    <div className="card">
      <h1>MFA Setup</h1>
      <p>Two-factor authentication (Google or Microsoft Authenticator) is required to continue.</p>

      {!data && <button onClick={start}>Start Setup</button>}

      {data && (
        <>
          <p>1. Scan the QR code using your authenticator app:</p>
          <img src={data.qrCodeDataUri} alt="MFA QR code" width="200" height="200" />
          <p>If you cannot scan the QR code, enter this key manually:</p>
          <code>{data.secret}</code>
          <form onSubmit={confirm}>
            <label>2. Enter the current 6-digit code from your authenticator app
              <input value={code} onChange={(e) => setCode(e.target.value)}
                     inputMode="numeric" maxLength={6} pattern="\d{6}" required />
            </label>
            <button>Confirm</button>
          </form>
        </>
      )}

      {error && <p className="error">{error}</p>}
      <button type="button" className="link" onClick={logout}>Log Out</button>
    </div>
  )
}