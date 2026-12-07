import { useEffect, useState } from 'react'
import { api } from '../../api'

const SIZE = 50

export default function AuditLog() {
  const [page, setPage] = useState(0)
  const [result, setResult] = useState({ page: -1, rows: [] })
  const [error, setError] = useState('')
  const [text, setText] = useState('')
  const [onlyFailed, setOnlyFailed] = useState(false)

  useEffect(() => {
    let cancelled = false
    api(`/admin/audit-logs?page=${page}&size=${SIZE}`)
      .then((rows) => {
        if (!cancelled) {
          setResult({ page, rows })
          setError('')
        }
      })
      .catch((err) => { if (!cancelled) setError(err.message) })
    return () => { cancelled = true }
  }, [page])

  const loading = result.page !== page && !error
  const needle = text.trim().toLowerCase()

  const rows = result.rows.filter((r) => {
    if (onlyFailed && r.success) return false
    if (!needle) return true
    return [r.actor, r.action, r.target, r.ipAddress, r.details]
      .some((v) => v && v.toLowerCase().includes(needle))
  })

  return (
    <>
      <h2>Audit Log</h2>

      <div className="filters">
        <input
          placeholder="Search (user, action, IP...)"
          value={text}
          onChange={(e) => setText(e.target.value)}
        />
        <label className="inline">
          <input type="checkbox" checked={onlyFailed} onChange={(e) => setOnlyFailed(e.target.checked)} />
          Failed only
        </label>
      </div>
      <p className="hint">Search and filters apply to the currently loaded page ({SIZE} most recent records per page).</p>

      {error && <p className="error">{error}</p>}
      {loading && <p>Loading...</p>}

      {!loading && !error && (
        <table>
          <thead>
            <tr>
              <th>Timestamp</th>
              <th>User</th>
              <th>Action</th>
              <th>Target</th>
              <th>IP Address</th>
              <th>Action result</th>
              <th>Details</th>
            </tr>
          </thead>
          <tbody>
            {rows.length === 0 && (
              <tr><td colSpan={7}>No records found.</td></tr>
            )}
            {rows.map((r, i) => (
              <tr key={`${r.timestamp}-${i}`} className={r.success ? '' : 'failed'}>
                <td>{new Date(r.timestamp).toLocaleString('en-GB')}</td>
                <td>{r.actor}</td>
                <td><code>{r.action}</code></td>
                <td>{r.target}</td>
                <td>{r.ipAddress}</td>
                <td>
                  <span className={r.success ? 'badge ok' : 'badge off'}>
                    {r.action === 'TRANSACTION_INITIALIZED' && r.success ? 'Created' : r.success ? 'Success' : 'Failure'}
                  </span>
                </td>
                <td>{r.details}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}

      <div className="pager">
        <button disabled={page === 0 || loading} onClick={() => setPage((p) => p - 1)}>
          Newer
        </button>
        <span>Page {page + 1}</span>
        <button disabled={loading || result.rows.length < SIZE} onClick={() => setPage((p) => p + 1)}>
          Older
        </button>
      </div>
    </>
  )
}
