import { useState } from 'react'
import { Navigate } from 'react-router-dom'
import { useAuth } from '../auth/AuthContext.jsx'

export default function Login() {
    const {user, login} = useAuth()
    const [username, setUsername] = useState('')
    const [password, setPassword] = useState('')
    const [totp, setTotp] = useState('')
    const [needTotp, setNeedTotp] = useState(false)
    const [error, setError] = useState('')
    const [loading, setLoading] = useState(false)

    if(user) return <Navigate to="/" replace />

    async function onSubmit(e) {
        e.preventDefault()
        setError('')
        setLoading(true)
        try {
            await login(username, password, needTotp ? totp : undefined)
        } catch(err) {
            if(err.message === 'MFA_REQUIRED') {
                setNeedTotp(true)
                setError('Enter code from Authenticator app.')
            } else {
                setError(err.message)
            }
        } finally {
            setLoading(false)
        }
    }

    return (
        <div className="card">
            <h1>PSP login</h1>
            <form onSubmit={onSubmit}>
                <label>Username
                    <input value={username} onChange={(e) => setUsername(e.target.value)} autoFocus required/>
                </label>
                <label>Password
                    <input type="password" value={password} onChange={(e) => setPassword(e.target.value)} required/>
                </label>
                {needTotp && (
                    <label>Application code (6 digits)
                        <input value={totp} onChange={(e) => setTotp(e.target.value)}
                        inputMode="numeric" maxLength={6} pattern="\d{6}" required/>
                    </label>
                )}
                {error && <p className="error">{error}</p>}
                <button disabled={loading}>{loading ? "Logging in..." : "Log in"}</button>
            </form>
        </div>
    )
}