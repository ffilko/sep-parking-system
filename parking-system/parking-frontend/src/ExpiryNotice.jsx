import { useEffect, useState } from 'react'
import { Link } from 'react-router'

const expiryTime = new Intl.DateTimeFormat('sr-Latn-RS', { timeStyle: 'short', timeZone: 'Europe/Belgrade' })

export default function ExpiryNotice({ token, onUnauthorized }) {
  const [orders, setOrders] = useState([])

  useEffect(() => {
    const controller = new AbortController()

    // The server decides which sessions are about to expire, so an extended one disappears by itself.
    async function load() {
      try {
        const response = await fetch('/api/parking-orders/expiring', {
          headers: { Authorization: `Bearer ${token}`, Accept: 'application/json' },
          signal: controller.signal,
        })
        if (controller.signal.aborted) return
        if (response.status === 401) {
          onUnauthorized()
          return
        }
        if (!response.ok) throw new Error('Zahtev nije uspeo')
        const result = await response.json()
        if (!controller.signal.aborted) setOrders(result)
      } catch {
        if (!controller.signal.aborted) {
          setOrders((previous) => previous.filter(({ session }) => Date.parse(session.expiresAt) > Date.now()))
        }
      }
    }

    load()
    const timer = setInterval(load, 15_000)
    return () => {
      controller.abort()
      clearInterval(timer)
    }
  }, [token, onUnauthorized])

  return (
    <div className="expiry-notices" role="status">
      {orders.map(({ id, registrationPlate, zoneName, session }) => (
        <p key={id} className="notice">
          <strong>Parking uskoro ističe.</strong> Vozilo {registrationPlate}, zona {zoneName}, ističe u{' '}
          {expiryTime.format(new Date(session.expiresAt))}.{' '}
          {session.openExtensionOrderId != null ? (
            <Link to={`/parking-nalozi/${session.openExtensionOrderId}`}>Dovrši produženje</Link>
          ) : session.extensionMinutes.length > 0 && (
            <Link to={`/parking-nalozi/${id}`}>Produži</Link>
          )}
        </p>
      ))}
    </div>
  )
}
