const TOKEN_KEY = 'psp_token'

export const getToken = () => sessionStorage.getItem(TOKEN_KEY)

export const setToken = (token) => {
    if (token) 
        sessionStorage.setItem(TOKEN_KEY, token)
    else
        sessionStorage.removeItem(TOKEN_KEY)
}

export class ApiError extends Error {
    constructor(status, message) {
        super(message)
        this.status = status
    }
}

export async function api(path, { method = 'GET', body, auth = true} = {}) {
    const headers = {}
    if (body !== undefined) headers['Content-Type'] = 'application/json'
    const token = getToken()
    if (auth && token) headers.Authorization = `Bearer ${token}`

    const res = await fetch(`/api${path}`, {
        method,
        headers,
        body: body !== undefined ? JSON.stringify(body) : undefined,
    })

    const text = await res.text()
    let data = null
    if(text) {
        try { 
            data = JSON.parse(text) 
        } 
        catch {
            data = text
        }
    }

    if(!res.ok) {
        throw new ApiError(res.status, data?.error ?? `Error ${res.status}`)
    }
    return data
}