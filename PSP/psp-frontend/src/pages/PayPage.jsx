
import { useEffect, useState } from 'react'
import { useParams } from 'react-router-dom'
import { api } from '../api'

export default function PayPage() {
    const { transactionId } = useParams()
    const [data, setData] = useState(null)
    const [error, setError] = useState('')
    const [selected, setSelected] = useState('')
    const [confirmed, setConfirmed] = useState(false)
    const [starting, setStarting] = useState(false)
    const [startError, setStartError] = useState('')

    useEffect(() => {
        let cancelled = false
        api(`/public/payments/${transactionId}`, { auth: false })
            .then((d) => { if (!cancelled) setData(d) })
            .catch((err) => { if (!cancelled) setError(err.message) })
        return () => { cancelled = true }
    }, [transactionId])

    if (error) {
        return <div className="card"><h1>Payment</h1><p className="error">{error}</p></div>
    }
    if (!data) {
        return <div className="card"><p>Loading...</p></div>
    }

    const chosen = data.methods.find((m) => m.code === selected)

    async function startPayment() {
        if (selected !== 'QR' && selected !== 'CARD') {
            setConfirmed(true)
            return
        }
        setStarting(true)
        setStartError('')
        try {
            const result = await api(`/public/payments/${transactionId}/method`, {
                method: 'POST',
                body: { method: selected },
                auth: false,
            })
            window.location.assign(result.paymentUrl)
        } catch (err) {
            setStartError(err.message)
            setStarting(false)
        }
    }

    return (
        <div className="card pay-card">
            <h1>Select a Payment Method</h1>
            <p className="hint">Merchant: <strong>{data.merchantName}</strong></p>
            <p className="amount">{Number(data.amount).toFixed(2)} {data.currency}</p>

            {data.methods.length === 0 && <p className="error">The merchant has no available payment methods.</p>}

            <div className="methods">
                {data.methods.map((m) => (
                    <label key={m.code} className={selected === m.code ? 'method selected' : 'method'}>
                        <input type="radio" name="method" value={m.code}
                            checked={selected === m.code} disabled={starting}
                            onChange={() => { setSelected(m.code); setConfirmed(false); setStartError('') }} />
                        {m.name}
                    </label>
                ))}
            </div>

            <button disabled={!selected || starting} onClick={startPayment}>
                {starting ? 'Opening bank…' : 'Continue'}
            </button>
            {startError && <p className="error" role="alert">{startError}</p>}

            {confirmed && chosen && (
                <p className="hint">
                    Selected: {chosen.name}. The next step (bank, PayPal, or cryptocurrency) will be available once the individual payment methods are implemented.
                </p>
            )}
        </div>
    )
}
