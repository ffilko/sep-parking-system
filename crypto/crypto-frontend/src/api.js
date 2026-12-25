export class ApiError extends Error {
  constructor(status, message) {
    super(message)
    this.name = 'ApiError'
    this.status = status
  }
}

export async function api(path, { method = 'GET', body, signal } = {}) {
  const headers = { Accept: 'application/json' }
  if (body !== undefined) headers['Content-Type'] = 'application/json'
  const payload = JSON.stringify(body)

  let response
  let text
  try {
    response = await fetch(`/api${path}`, {
      method,
      headers,
      body: payload,
      signal,
      cache: 'no-store',
    })
    text = await response.text()
  } catch (error) {
    if (signal?.aborted || error.name === 'AbortError') throw error
    throw new ApiError(0, 'Could not reach the crypto service.')
  }

  let data = null
  if (text) {
    try {
      data = JSON.parse(text)
    } catch {
      data = text
    }
  }

  if (!response.ok) {
    throw new ApiError(response.status, data?.error ?? `Error ${response.status}`)
  }
  return data
}

export const getHealth = (signal) => api('/health', { signal })
