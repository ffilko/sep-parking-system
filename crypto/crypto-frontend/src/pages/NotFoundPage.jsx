import { Link } from 'react-router-dom'

export default function NotFoundPage() {
  return (
    <>
      <h1>Page not found</h1>
      <p>Check the link or open the payment page from your parking order.</p>
      <Link to="/">Back to Crypto Checkout</Link>
    </>
  )
}
