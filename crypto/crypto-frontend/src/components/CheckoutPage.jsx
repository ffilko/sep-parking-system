import { Link } from 'react-router-dom'

export function CheckoutButton({ to, children, ...props }) {
  return to
    ? <Link className="button" to={to} {...props}>{children}</Link>
    : <button className="button" type="button" {...props}>{children}</button>
}

export function StatusMessage({ tone = 'neutral', children }) {
  return (
    <p className={`status status--${tone}`} role="status">
      {children}
    </p>
  )
}

export function CheckoutPage({ title, description, children }) {
  return (
    <>
      <h1 id="page-title">{title}</h1>
      <p>{description}</p>
      {children}
    </>
  )
}
