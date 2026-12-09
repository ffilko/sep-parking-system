
import { useState } from 'react'
import { api } from '../../api'

function formatBankAccount(value) {
  const digits = value.replace(/\D/g, '').slice(0, 18)

  if (digits.length <= 3) return digits
  if (digits.length <= 16) {
    return `${digits.slice(0, 3)}-${digits.slice(3)}`
  }

  return `${digits.slice(0, 3)}-${digits.slice(3, 16)}-${digits.slice(16)}`
}

export default function BankAccountForm({ onSaved }) {
  const [value, setValue] = useState('')
  const [message, setMessage] = useState('')
  const [error, setError] = useState('')
  const [loading, setLoading] = useState(false)

  async function onSubmit(e) {
    e.preventDefault()
    setError('')
    setMessage('')

    const bankAccount = value.replace(/\D/g, '')

    if (bankAccount.length !== 18) {
      setError('Bank account number must contain exactly 18 digits.')
      return
    }

    setLoading(true)

    try {
      const updated = await api('/client/me/bank-account', {
        method: 'PUT',
        body: { bankAccount },
      })

      onSaved(updated)
      setValue('')
      setMessage('Bank account saved successfully.')
    } catch (err) {
      setError(err.message)
    } finally {
      setLoading(false)
    }
  }

  return (
    <>
      <h3>Bank Account for Receiving Payments</h3>

      <form className="panel" onSubmit={onSubmit}>
        <label>
          Bank Account Number
          <input
            type="text"
            inputMode="numeric"
            autoComplete="off"
            value={value}
            onChange={(e) => setValue(formatBankAccount(e.target.value))}
            placeholder="XXX-XXXXXXXXXXXXX-XX"
            maxLength={21}
            required
          />
        </label>

        <p className="hint">
          Enter 18 digits. Hyphens are added automatically.
        </p>

        {error && <p className="error">{error}</p>}
        {message && <p className="success">{message}</p>}

        <div className="row">
          <button disabled={loading}>
            {loading ? 'Saving...' : 'Save Bank Account'}
          </button>
        </div>
      </form>
    </>
  )
}
