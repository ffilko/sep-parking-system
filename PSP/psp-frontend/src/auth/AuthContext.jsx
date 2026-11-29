import { createContext, useCallback, useContext, useMemo, useState } from 'react'
import { api, getToken, setToken as storeToken } from '../api'

const AuthContext = createContext(null)

function decode(token) {
    try {
        const payload = token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/')
        return JSON.parse(atob(payload))
    } catch {
        return null
    }
}

function userFromToken(token) {
    if (!token) return null
    const p = decode(token)
    if (!p || p.exp * 1000 < Date.now()) return null
    return {
        username: p.sub,
        role: p.role,
        mustChangePassword: !!p.pwdChange,
        mfaSetupRequired: !!p.mfaSetup,
    }
}

export function AuthProvider({ children }) {
    const [token, setTokenState] = useState(() => getToken())

    const applyToken = useCallback((t) => {
        storeToken(t)
        setTokenState(t)
    }, [])

    const user = useMemo(() => userFromToken(token), [token])

    const login = async (username, password, totpCode) => {
        const body = { username, password }
        if (totpCode) body.totpCode = totpCode
        const res = await api('/auth/login', { method: 'POST', body, auth: false })
        applyToken(res.token)
    }

    const changePassword = async (currentPassword, newPassword) => {
        const res = await api('/auth/change-password', {
        method: 'POST',
        body: { currentPassword, newPassword },
        })
        applyToken(res.token)
    }

    const logout = () => applyToken(null)

    return (
        <AuthContext.Provider value={{ user, login, changePassword, logout, applyToken }}>
            {children}
        </AuthContext.Provider>
    )
}

export const useAuth = () => useContext(AuthContext)