import { useState } from 'react'

function Row({ label, value }) {
  const [copied, setCopied] = useState(false)

  async function copy() {
    try {
      await navigator.clipboard.writeText(value)
      setCopied(true)
      setTimeout(() => setCopied(false), 1500)
    } catch {
      // clipboard nije dostupan, korisnik može ručno da selektuje tekst
    }
  }

  return (
    <div className="cred-row">
      <span className="cred-label">{label}</span>
      <code>{value}</code>
      <button type="button" onClick={copy}>{copied ? 'Copied' : 'Copy'}</button>
    </div>
  )
}

export default function CredentialsBox({ items }) {
  return (
    <div className="secret-box">
      <p className="warning">
        Save these credentials immediately. For security reasons, they are
        displayed only once and cannot be viewed again.
      </p>
      {items.map((i) => (
        <Row key={i.label} label={i.label} value={i.value} />
      ))}
    </div>
  )
}