import { useEffect, useState } from 'react'
import { getHealth } from '../api.js'
import { CheckoutButton, CheckoutPage, StatusMessage } from '../components/CheckoutPage.jsx'

const messages = {
  checking: 'Checking service availability...',
  online: 'Crypto service is online.',
  offline: 'Crypto service is unavailable.',
}

export default function HomePage() {
  const [status, setStatus] = useState('checking')

  useEffect(() => {
    if (status !== 'checking') return

    const controller = new AbortController()
    const signal = AbortSignal.any([controller.signal, AbortSignal.timeout(5000)])
    getHealth(signal)
      .then((health) => health?.status === 'UP')
      .catch(() => false)
      .then((online) => {
        if (!controller.signal.aborted) setStatus(online ? 'online' : 'offline')
      })

    return () => controller.abort()
  }, [status])

  return (
    <CheckoutPage
      title="Crypto Checkout"
      description="To pay for parking with Ethereum, open your parking order and choose Cryptocurrency."
    >
      <StatusMessage tone={status}>{messages[status]}</StatusMessage>
      <CheckoutButton disabled={status === 'checking'} onClick={() => setStatus('checking')}>
        {status === 'offline' ? 'Try again' : 'Check service status'}
      </CheckoutButton>
    </CheckoutPage>
  )
}
