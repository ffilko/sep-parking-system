import { useEffect, useState } from 'react'
import { Link, useNavigate, useOutletContext, useParams } from 'react-router'
import { fetchParkingPrice } from './parkingPrice.js'
import { createVehicle, vehicleError } from './vehicleApi.js'

const statusLabels = {
  PENDING_PAYMENT: 'Čeka potvrdu plaćanja',
  PAID: 'Plaćeno',
  PAYMENT_FAILED: 'Plaćanje nije uspelo',
  REFUND_PENDING: 'Produženje nije primenjeno, čeka povraćaj novca',
  REFUNDED: 'Produženje nije primenjeno, novac je vraćen',
}

const sessionDate = new Intl.DateTimeFormat('sr-Latn-RS', {
  dateStyle: 'medium',
  timeStyle: 'short',
  timeZone: 'Europe/Belgrade',
})

export function ParkingOrders({ numberFormat }) {
  const { token, onUnauthorized } = useOutletContext()
  const [result, setResult] = useState({ status: 'loading' })
  const [attempt, setAttempt] = useState(0)
  const [now, setNow] = useState(Date.now)

  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), 1000)
    return () => clearInterval(timer)
  }, [])

  useEffect(() => {
    const controller = new AbortController()
    async function loadOrders() {
      try {
        const response = await fetch('/api/parking-orders', {
          headers: { Authorization: `Bearer ${token}`, Accept: 'application/json' },
          signal: controller.signal,
        })
        if (controller.signal.aborted) return
        if (response.status === 401) {
          onUnauthorized()
          return
        }
        if (!response.ok) throw new Error('Zahtev nije uspeo')
        const orders = await response.json()
        if (!controller.signal.aborted) setResult({ status: 'success', orders })
      } catch {
        if (!controller.signal.aborted) setResult({ status: 'error' })
      }
    }
    loadOrders()
    return () => controller.abort()
  }, [token, onUnauthorized, attempt])

  return (
    <main className="parking-page order-page">
      <header className="page-heading"><h1>Moji parking nalozi</h1></header>
      {result.status === 'loading' && <p className="notice" role="status">Učitavanje parking naloga…</p>}
      {result.status === 'error' && (
        <div className="notice account-form">
          <p role="alert">Parking naloge trenutno nije moguće učitati.</p>
          <button type="button" onClick={() => {
            setResult({ status: 'loading' })
            setAttempt((previous) => previous + 1)
          }}>Pokušaj ponovo</button>
        </div>
      )}
      {result.status === 'success' && (result.orders.length === 0 ? (
        <div className="notice">
          <p>Još nemate parking naloga.</p>
          <Link to="/kupi-parking">Kupi parking</Link>
        </div>
      ) : (
        <ul className="zone-list order-list" aria-label="Parking nalozi">
          {result.orders.map(({ id, zoneName, registrationPlate, createdAt, status, session, previousExpiresAt, ...price }) => (
            <li key={id} className="zone-card order-card">
              <header className="order-card-header">
                <div>
                  <h2>{previousExpiresAt ? 'Produženje' : 'Parking nalog'} #{id}</h2>
                  <p>{zoneName} · {registrationPlate}</p>
                </div>
                <p className="order-status"><strong>{statusLabels[status] ?? status}</strong></p>
              </header>
              <dl className="zone-duration">
                <div><dt>Kreiran</dt><dd>{sessionDate.format(new Date(createdAt))}</dd></div>
                <PriceDetails price={price} numberFormat={numberFormat} />
                {session && (
                  <>
                    <div><dt>Sesija</dt><dd>{Date.parse(session.expiresAt) > now ? 'Aktivno' : 'Isteklo'}</dd></div>
                    <div><dt>Početak</dt><dd>{sessionDate.format(new Date(session.startsAt))}</dd></div>
                    <div><dt>Kraj</dt><dd>{sessionDate.format(new Date(session.expiresAt))}</dd></div>
                  </>
                )}
              </dl>
              <Link className="form-link" to={`/parking-nalozi/${id}`} aria-label={`Detalji parking naloga #${id}`}>
                Pogledaj nalog
              </Link>
            </li>
          ))}
        </ul>
      ))}
    </main>
  )
}

function PriceDetails({ price, numberFormat }) {
  return (
    <>
      <div><dt>Traženo trajanje</dt><dd>{price.durationMinutes} min</dd></div>
      <div><dt>Efektivno trajanje</dt><dd>{price.effectiveDurationMinutes} min</dd></div>
      <div><dt>Naplativi sati</dt><dd>{price.billableHours}</dd></div>
      <div><dt>Ukupan iznos</dt><dd>{numberFormat.format(price.totalPrice)} {price.currency}</dd></div>
    </>
  )
}

async function requestPaymentUrl(orderId, authorization) {
  const response = await fetch(`/api/parking-orders/${encodeURIComponent(orderId)}/payment`, {
    method: 'POST',
    headers: authorization,
  })
  return response
}

function ExtendSession({ session, zoneId, numberFormat, onChanged }) {
  const { token, onUnauthorized } = useOutletContext()
  const navigate = useNavigate()
  const [now, setNow] = useState(Date.now)
  const [preview, setPreview] = useState(null)
  const [operation, setOperation] = useState(null)
  const [error, setError] = useState('')

  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), 1000)
    return () => clearInterval(timer)
  }, [])

  if (Date.parse(session.expiresAt) <= now) return <p className="notice price-feedback">Parking sesija je istekla.</p>
  if (session.openExtensionOrderId != null) {
    return (
      <p className="notice price-feedback">
        Produženje čeka plaćanje. <Link to={`/parking-nalozi/${session.openExtensionOrderId}`}>Otvori nalog za produženje</Link>
      </p>
    )
  }
  if (session.extensionMinutes.length === 0) {
    return <p className="notice price-feedback">Ovu sesiju nije moguće dodatno produžiti.</p>
  }

  async function submit(event) {
    event.preventDefault()
    if (operation) return
    const page = event.currentTarget.closest('main')
    const durationMinutes = Number(new FormData(event.currentTarget).get('durationMinutes'))
    const previewOnly = event.nativeEvent.submitter?.value !== 'extend'
    const authorization = { Authorization: `Bearer ${token}`, Accept: 'application/json' }

    setPreview(null)
    setError('')
    setOperation(previewOnly ? 'Obračun cene je u toku…' : 'Priprema produženja…')
    try {
      const response = previewOnly
        ? await fetchParkingPrice(zoneId, durationMinutes)
        : await fetch(`/api/parking-sessions/${session.id}/extensions`, {
          method: 'POST',
          headers: { ...authorization, 'Content-Type': 'application/json' },
          body: JSON.stringify({ durationMinutes }),
        })
      if (!page.isConnected) return
      if (response.status === 401) {
        onUnauthorized()
      } else if (response.status === 400 || response.status === 409) {
        setError('Produženje više nije moguće pod ovim uslovima. Podaci o sesiji su osveženi.')
        onChanged()
      } else if (!response.ok) {
        throw new Error('Zahtev nije uspeo')
      } else {
        const result = await response.json()
        if (!page.isConnected) return
        if (previewOnly) {
          setPreview(result)
          return
        }
        setOperation('Preusmeravanje na plaćanje…')
        const payment = await requestPaymentUrl(result.id, authorization)
        if (!page.isConnected) return
        if (payment.status === 401) {
          onUnauthorized()
        } else if (payment.ok) {
          window.location.assign((await payment.json()).paymentUrl)
        } else {
          navigate(`/parking-nalozi/${result.id}`)
        }
      }
    } catch {
      if (page.isConnected) setError('Produženje trenutno nije dostupno. Pokušajte ponovo.')
    } finally {
      if (page.isConnected) setOperation(null)
    }
  }

  return (
    <form className="account-form price-feedback" onSubmit={submit} onChange={() => setPreview(null)}>
      <label>
        Produži parking za
        <select name="durationMinutes" disabled={Boolean(operation)}>
          {session.extensionMinutes.map((minutes) => <option key={minutes} value={minutes}>{minutes} min</option>)}
        </select>
      </label>
      <div className="order-actions">
        <button type="submit" value="preview" className="button-secondary" disabled={Boolean(operation)}>Izračunaj cenu</button>
        <button type="submit" value="extend" disabled={Boolean(operation)}>Produži i plati</button>
      </div>
      {preview && (
        <dl className="zone-duration price-result" aria-label="Cena produženja">
          <PriceDetails price={preview} numberFormat={numberFormat} />
        </dl>
      )}
      {operation && <p role="status">{operation}</p>}
      {error && <p className="notice notice-error" role="alert">{error}</p>}
    </form>
  )
}

export default function ParkingOrder({ zones, numberFormat }) {
  const { token, list: vehicles, onUnauthorized, rememberVehicle } = useOutletContext()
  const navigate = useNavigate()
  const [preview, setPreview] = useState(null)
  const [operation, setOperation] = useState(null)
  const [error, setError] = useState('')
  const [vehicleId, setVehicleId] = useState('')
  const [newPlate, setNewPlate] = useState(null)
  const [savingVehicle, setSavingVehicle] = useState(false)
  const [plateError, setPlateError] = useState('')
  const addingVehicle = newPlate !== null
  const authorization = { Authorization: `Bearer ${token}`, Accept: 'application/json' }
  const ready = zones.status === 'success' && zones.zones.length > 0
    && vehicles.status === 'success'

  async function saveVehicle() {
    const plate = newPlate.trim()
    if (!plate || plate.length > 20) {
      setPlateError(vehicleError(400))
      return
    }

    setSavingVehicle(true)
    setPlateError('')
    try {
      const response = await createVehicle(token, plate)
      if (response.status === 401) {
        onUnauthorized()
      } else if (!response.ok) {
        setPlateError(vehicleError(response.status))
      } else {
        const vehicle = await response.json()
        rememberVehicle(vehicle)
        setVehicleId(String(vehicle.id))
        setNewPlate(null)
      }
    } catch {
      setPlateError(vehicleError())
    } finally {
      setSavingVehicle(false)
    }
  }

  async function submit(event) {
    event.preventDefault()
    if (addingVehicle || operation) return
    const form = event.currentTarget
    const page = form.closest('main')
    const fields = new FormData(form)
    const zoneId = Number(fields.get('zoneId'))
    const vehicleId = Number(fields.get('vehicleId'))
    const durationMinutes = Number(fields.get('durationMinutes'))
    const zone = zones.zones.find(({ id }) => id === zoneId)
    const previewOnly = event.nativeEvent.submitter?.value !== 'create'

    setPreview(null)
    setError('')
    setOperation(previewOnly ? 'Obračun cene je u toku…' : 'Kreiranje parking naloga…')

    try {
      const response = previewOnly
        ? await fetchParkingPrice(zoneId, durationMinutes)
        : await fetch('/api/parking-orders', {
          method: 'POST',
          headers: { ...authorization, 'Content-Type': 'application/json' },
          body: JSON.stringify({ zoneId, vehicleId, durationMinutes }),
        })
      if (!page.isConnected) return
      if (response.status === 401) {
        onUnauthorized()
      } else if (response.status === 400) {
        setError(`Proverite trajanje. Zona prihvata najmanje ${zone.minDurationMinutes} min, a efektivno trajanje može biti najviše ${zone.maxDurationMinutes} min.`)
      } else if (response.status === 404) {
        setError('Izabrana zona ili vozilo više nije dostupno. Osvežite podatke i pokušajte ponovo.')
      } else if (!response.ok) {
        throw new Error('Zahtev nije uspeo')
      } else {
        const result = await response.json()
        if (!page.isConnected) return
        if (previewOnly) {
          setPreview(result)
        } else {
          setOperation('Preusmeravanje na plaćanje...')
          const payment = await requestPaymentUrl(result.id, authorization)
          if (!page.isConnected) return
          if (payment.status === 401) {
            onUnauthorized()
          } else if (payment.ok) {
            const { paymentUrl } = await payment.json()
            window.location.assign(paymentUrl)
            return
          } else {
            navigate(`/parking-nalozi/${encodeURIComponent(result.id)}`)
          }
        }
      }
    } catch {
      if (page.isConnected) {
        setError(previewOnly ? 'Obračun trenutno nije dostupan.' : 'Kreiranje parking naloga trenutno nije dostupno.')
      }
    } finally {
      if (page.isConnected) setOperation(null)
    }
  }

  return (
    <main className="parking-page order-page">
      <header className="page-heading"><h1>Kupi parking</h1></header>

      {zones.status === 'loading' && <p className="notice" role="status">Učitavanje parking zona…</p>}
      {zones.status === 'error' && <p className="notice notice-error" role="alert">Zone trenutno nije moguće učitati. Osvežite stranicu.</p>}
      {zones.status === 'success' && zones.zones.length === 0 && <p className="notice">Trenutno nema parking zona.</p>}

      {vehicles.status === 'loading' && <p className="notice" role="status">Učitavanje vozila…</p>}
      {vehicles.status === 'error' && (
        <div className="notice account-form">
          <p role="alert">Vozila trenutno nije moguće učitati.</p>
          <Link className="form-link" to="/moja-vozila">Idi na moja vozila</Link>
        </div>
      )}

      {ready && (
        <form className="zone-card account-form order-form" onSubmit={submit} onChange={() => setPreview(null)}>
          <label>
            Parking zona
            <select name="zoneId" required disabled={Boolean(operation)}>
              <option value="">Izaberite zonu</option>
              {zones.zones.map((zone) => <option key={zone.id} value={zone.id}>{zone.name}</option>)}
            </select>
          </label>
          {addingVehicle ? (
            <div className="account-form">
              <label>
                Registarska oznaka
                <input
                  type="text"
                  autoFocus
                  value={newPlate}
                  disabled={savingVehicle}
                  aria-invalid={Boolean(plateError)}
                  aria-describedby={plateError ? 'new-plate-error' : undefined}
                  onChange={(event) => {
                    setNewPlate(event.target.value)
                    setPlateError('')
                  }}
                  onKeyDown={(event) => {
                    if (event.key === 'Enter' && !event.nativeEvent.isComposing) {
                      event.preventDefault()
                      if (!savingVehicle && !event.repeat) saveVehicle()
                    }
                  }}
                />
              </label>
              {plateError && <p id="new-plate-error" role="alert">{plateError}</p>}
              <div className="order-actions">
                <button type="button" onClick={saveVehicle} disabled={savingVehicle}>
                  {savingVehicle ? 'Čuvanje…' : 'Sačuvaj vozilo'}
                </button>
                <button type="button" className="button-secondary" disabled={savingVehicle} onClick={() => {
                  setPlateError('')
                  setNewPlate(null)
                }}>Otkaži</button>
              </div>
            </div>
          ) : (
            <label>
              Vozilo
              <select name="vehicleId" value={vehicleId} required disabled={Boolean(operation)} onChange={(event) => {
                if (event.target.value === 'add') setNewPlate('')
                else setVehicleId(event.target.value)
              }}>
                <option value="" disabled>Izaberite vozilo</option>
                {vehicles.vehicles.map((vehicle) => <option key={vehicle.id} value={vehicle.id}>{vehicle.registrationPlate}</option>)}
                <option value="add">+ Dodaj vozilo</option>
              </select>
            </label>
          )}
          <label>
            Trajanje u minutima
            <input name="durationMinutes" type="number" inputMode="numeric" min="1" max="2147483647" step="1" required disabled={Boolean(operation)} />
          </label>
          <div className="order-actions">
            <button type="submit" value="preview" className="button-secondary" disabled={Boolean(operation) || addingVehicle || !vehicleId}>Izračunaj cenu</button>
            <button type="submit" value="create" disabled={Boolean(operation) || addingVehicle || !vehicleId}>Kreiraj parking nalog</button>
          </div>
          {preview && (
            <dl className="zone-duration price-result" aria-label="Obračun cene">
              <PriceDetails price={preview} numberFormat={numberFormat} />
            </dl>
          )}
        </form>
      )}

      {operation && <p className="notice price-feedback" role="status">{operation}</p>}
      {error && <p className="notice notice-error price-feedback" role="alert">{error}</p>}

    </main>
  )
}

export function ParkingOrderDetails({ numberFormat }) {
  const { orderId } = useParams()
  return <OrderDetails key={orderId} orderId={orderId} numberFormat={numberFormat} />
}

function OrderDetails({ orderId, numberFormat }) {
  const { token, onUnauthorized } = useOutletContext()
  const [order, setOrder] = useState(null)
  const [loading, setLoading] = useState(true)
  const [error, setError] = useState('')
  const [revision, setRevision] = useState(0)

  useEffect(() => {
    const controller = new AbortController()
    const refreshUntil = Date.now() + 60_000
    let refreshTimer

    function refresh() {
      if (!controller.signal.aborted && Date.now() < refreshUntil) {
        refreshTimer = setTimeout(loadOrder, 3000)
      }
    }

    async function loadOrder() {
      try {
        const lookup = /^\d+$/.test(orderId) ? encodeURIComponent(orderId) : `reference/${encodeURIComponent(orderId)}`
        const response = await fetch(`/api/parking-orders/${lookup}`, {
          headers: { Authorization: `Bearer ${token}`, Accept: 'application/json' },
          signal: controller.signal,
        })

        if (controller.signal.aborted) return
        if (response.status === 401) {
          onUnauthorized()
        } else if (response.status === 404) {
          setError('Parking nalog nije pronađen.')
        } else if (!response.ok) {
          throw new Error('Zahtev nije uspeo')
        } else {
          const result = await response.json()
          if (!controller.signal.aborted) {
            setOrder(result)
            setError('')
            if (['PENDING_PAYMENT', 'REFUND_PENDING'].includes(result.status)) refresh()
          }
        }
      } catch {
        if (!controller.signal.aborted) {
          setError('Status naloga trenutno nije moguće proveriti. Pokušajte ponovo.')
          refresh()
        }
      } finally {
        if (!controller.signal.aborted) setLoading(false)
      }
    }

    loadOrder()
    return () => {
      controller.abort()
      clearTimeout(refreshTimer)
    }
  }, [orderId, token, onUnauthorized, revision])

  function checkStatus() {
    setLoading(true)
    setError('')
    setRevision((previous) => previous + 1)
  }

  return (
    <main className="parking-page">
      <header className="page-heading"><h1>{order ? `${order.previousExpiresAt ? 'Produženje' : 'Parking nalog'} #${order.id}` : 'Parking nalog'}</h1></header>
      {loading && <p className="notice" role="status">Provera statusa naloga…</p>}
      {error && <p className="notice notice-error" role="alert">{error}</p>}
      {(order || !loading) && (
        <section className="price-panel" aria-labelledby="order-heading">
          <h2 id="order-heading">Status naloga</h2>
          {order && (
            <>
              <p className="order-status" role="status">
                <strong>{statusLabels[order.status] ?? 'Nepoznat status'}</strong>
              </p>
              <dl className="zone-duration price-result">
                <div><dt>Zona</dt><dd>{order.zoneName}</dd></div>
                <div><dt>Vozilo</dt><dd>{order.registrationPlate}</dd></div>
                <PriceDetails price={order} numberFormat={numberFormat} />
              </dl>

              {order.status === 'PAID' && order.session?.id != null && (
                <>
                  <dl className="zone-duration price-result" aria-label="Parking sesija">
                    <div><dt>ID sesije</dt><dd>{order.session.id}</dd></div>
                    <div><dt>Početak sesije</dt><dd>{sessionDate.format(new Date(order.session.startsAt))}</dd></div>
                    {order.previousExpiresAt && (
                      <div><dt>Prethodni istek</dt><dd>{sessionDate.format(new Date(order.previousExpiresAt))}</dd></div>
                    )}
                    <div><dt>Ističe</dt><dd>{sessionDate.format(new Date(order.session.expiresAt))}</dd></div>
                  </dl>
                  <ExtendSession session={order.session} zoneId={order.zoneId} numberFormat={numberFormat} onChanged={checkStatus} />
                </>
              )}
            </>
          )}

          <div className="account-form price-feedback">
            <button type="button" onClick={checkStatus} disabled={loading}>Proveri status</button>
            {order?.status === 'PENDING_PAYMENT' && (
              <button
                type="button"
                onClick={async () => {
                  const res = await requestPaymentUrl(order.id, { Authorization: `Bearer ${token}`, Accept: 'application/json' })
                  if (res.ok) window.location.assign((await res.json()).paymentUrl)
                  else if (res.status === 409) setError('Ovaj nalog više ne može da se plati.')
                  else setError('Servis za plaćanje trenutno nije dostupan. Pokušajte ponovo.')
                }}
              >
                Nastavi plaćanje
              </button>
            )}
          </div>
        </section>
      )}
    </main>
  )
}
