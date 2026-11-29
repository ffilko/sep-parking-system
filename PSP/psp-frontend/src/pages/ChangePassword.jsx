import { useState } from 'react'
import { useNavigate } from 'react-router-dom'
import { useAuth } from '../auth/AuthContext.jsx'

export default function ChangePassword() {
  const { changePassword, logout } = useAuth()
  const navigate = useNavigate()
  const [current, setCurrent] = useState('')
  const [next, setNext] = useState('')
  const [confirm, setConfirm] = useState('')
  const [error, setError] = useState('')

  async function onSubmit(e) {
    e.preventDefault()
    setError('')
    if (next.length < 12) return setError('New password must contain at least 12 characters.')
    if (next !== confirm) return setError('Passwords do not match.')
    try {
      await changePassword(current, next)
      navigate('/')
    } catch (err) {
      setError(err.message)
    }
  }

  return (
    <div className="card">
      <h1>Change Password</h1>
      <form onSubmit={onSubmit}>
        <label>Current Password
          <input type="password" value={current} onChange={(e) => setCurrent(e.target.value)} required />
        </label>
        <label>New Password (minimum 12 characters)
          <input type="password" value={next} onChange={(e) => setNext(e.target.value)} required />
        </label>
        <label>Confirm New Password
          <input type="password" value={confirm} onChange={(e) => setConfirm(e.target.value)} required />
        </label>
        {error && <p className="error">{error}</p>}
        <button>Change Password</button>
        <button type="button" className="link" onClick={logout}>Log out</button>
      </form>
    </div>
  )
}