import { useEffect, useState } from 'react'
import { useParams } from 'react-router-dom'
import { api } from '../api'
import { connectAccounts, formatEth, sendPayment } from '../wallet'
import { CheckoutButton, CheckoutPage, StatusMessage } from '../components/CheckoutPage.jsx'

const messages = {
  WAITING_FOR_PAYMENT: 'Review the amount and confirm in MetaMask. Network fees are additional.',
  SUBMITTED: 'Transaction submitted. Do not send a second payment.',
  CONFIRMING: 'Waiting for Sepolia confirmations.',
  SUCCESS: 'Payment confirmed. Parking will receive the confirmation automatically.',
  FAILED: 'This transaction could not be verified. Check its details before starting a new order.',
  CANCELLED: 'Payment cancelled.',
  EXPIRED: 'This quote expired. Do not send funds.',
  MANUAL_REVIEW: 'Payment requires review. Save the transaction hash and contact Parking Service.',
}

export default function CryptoPaymentPage() {
  const { token } = useParams()
  return <Checkout key={token} token={token} />
}

function Checkout({ token }) {
  const path = '/checkout/' + encodeURIComponent(token)
  const [payment, setPayment] = useState(null)
  const [error, setError] = useState('')
  const [syncError, setSyncError] = useState('')
  const [busy, setBusy] = useState(false)
  const [now, setNow] = useState(Date.now)
  const [pending, setPending] = useState('')
  const loaded = Boolean(payment)
  const waiting = payment?.status === 'WAITING_FOR_PAYMENT'
  const processing = ['SUBMITTED', 'CONFIRMING'].includes(payment?.status)

  useEffect(() => {
    if (busy || (loaded && !waiting && !processing && !pending)) return
    let disposed = false
    let timer
    async function refresh() {
      try {
        let current = await api(path)
        if (disposed) return
        const key = 'sep-transfer:' + current.data
        const hash = pending || localStorage.getItem(key)
        if (hash && !current.hash) {
          setPending(hash)
          current = await api(path + '/submit', { method: 'POST', body: { hash } })
        }
        if (disposed) return
        if (current.hash) {
          localStorage.removeItem(key)
          setPending('')
        }
        setSyncError('')
        setPayment(current)
      } catch (err) {
        if (!disposed) setSyncError(err.message)
      }
      if (!disposed) timer = setTimeout(refresh, 4000)
    }
    timer = setTimeout(refresh, 0)
    return () => { disposed = true; clearTimeout(timer) }
  }, [path, busy, pending, waiting, processing, loaded])

  useEffect(() => {
    if (!waiting) return
    const timer = setInterval(() => setNow(Date.now()), 1000)
    return () => clearInterval(timer)
  }, [waiting])

  const [accounts, setAccounts] = useState([])
  const [selected, setSelected] = useState('')
  const [connecting, setConnecting] = useState(false)

  useEffect(() => {
    const provider = window.ethereum
    if (!waiting || !provider?.isMetaMask) return
    let current = true
    function update(list) {
      current = false
      setAccounts(list)
      setSelected(list[0] ?? '')
      setError('')
    }
    provider.on('accountsChanged', update)
    provider.request({ method: 'eth_accounts' }).then(list => {
      if (current) update(list)
    }).catch(() => { /* The connect button can request access again. */ })
    return () => {
      current = false
      provider.removeListener('accountsChanged', update)
    }
  }, [waiting])

  async function chooseAccount() {
    setConnecting(true)
    setError('')
    try {
      const list = await connectAccounts(accounts.length > 0)
      setAccounts(list)
      setSelected(list[0] ?? '')
    } catch (err) {
      setError(err.code === 4001 ? 'Account selection cancelled.' : err.message)
    } finally {
      setConnecting(false)
    }
  }

  async function act(cancel) {
    setBusy(true)
    setError('')
    try {
      await navigator.locks.request('sep-transfer:' + payment.data, async () => {
        const current = await api(path)
        setPayment(current)
        const key = 'sep-transfer:' + current.data
        if (current.status !== 'WAITING_FOR_PAYMENT' || localStorage.getItem(key)) return
        if (cancel) {
          setPayment(await api(path + '/cancel', { method: 'POST' }))
          return
        }
        const hash = await sendPayment(current, selected)
        setPending(hash)
        localStorage.setItem(key, hash)
      })
    } catch (err) {
      setError(err.code === 4001 ? 'Request rejected in MetaMask.' : err.message)
    } finally {
      setBusy(false)
    }
  }

  if (!payment) return <CheckoutPage title="Payment details" description={syncError || 'Loading…'} />
  const seconds = Math.max(0, Math.ceil((Date.parse(payment.expiresAt) - now) / 1000))
  const hash = payment.hash || pending
  const active = waiting && !hash
  const recipientSelected = selected.toLowerCase() === payment.recipient.toLowerCase()
  return (
    <CheckoutPage title={payment.amount + ' RSD'} description={formatEth(payment.wei) + ' Sepolia ETH'}>
      {active && selected && (
        <div className="wallet-choice">
          <label htmlFor="payer">Pay from · MetaMask</label>
          <button type="button" disabled={busy || connecting} onClick={chooseAccount}>Change account</button>
          {accounts.length > 1
            ? <select id="payer" value={selected} disabled={busy || connecting}
                onChange={event => { setSelected(event.target.value); setError('') }}>
                {accounts.map(address => <option key={address} value={address}>{address}</option>)}
              </select>
            : <output id="payer">{selected}</output>}
        </div>
      )}
      <dl className="quote">
        <dt>1 ETH in RSD</dt><dd>{payment.price}</dd>
        <dt>Recipient</dt><dd>{payment.recipient}</dd>
        {active && <><dt>Time left</dt><dd>{Math.floor(seconds / 60)}:{String(seconds % 60).padStart(2, '0')}</dd></>}
        {hash && <><dt>Transaction</dt><dd><a href={'https://sepolia.etherscan.io/tx/' + hash}
          target="_blank" rel="noreferrer">{hash}</a></dd></>}
        {processing && <><dt>Confirmations</dt><dd>{payment.confirmations} / {payment.required}</dd></>}
      </dl>
      <StatusMessage tone={payment.status === 'SUCCESS' ? 'online' : 'neutral'}>
                {pending ? 'Saving your transaction. Do not pay again.'
          : active && !selected ? 'Connect MetaMask to choose the account you want to pay from.'
          : active && recipientSelected ? 'Choose a customer account. This is the parking recipient.'
          : messages[payment.status]}
      </StatusMessage>
      {(syncError || error) && <StatusMessage tone="offline">{syncError || error}</StatusMessage>}
      {active && <>
        <CheckoutButton disabled={busy || connecting || !seconds || recipientSelected} onClick={selected ? () => act(false) : chooseAccount}>
          {busy || connecting ? 'Please wait…' : selected ? 'Pay with MetaMask' : 'Connect MetaMask'}
        </CheckoutButton>
        <button className="cancel" type="button" disabled={busy || connecting} onClick={() => act(true)}>Cancel payment</button>
      </>}
      {!waiting && !processing && !pending && <a className="button" href={payment.returnUrl}>Return to Parking</a>}
    </CheckoutPage>
  )
}
