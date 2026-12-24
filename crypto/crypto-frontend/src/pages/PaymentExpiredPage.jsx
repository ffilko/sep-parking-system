import { CheckoutButton, CheckoutPage, StatusMessage } from '../components/CheckoutPage.jsx'

export default function PaymentExpiredPage() {
  return (
    <CheckoutPage
      title="Payment expiry"
      description="If your link has expired, request a new one from your parking order."
    >
      <StatusMessage>The expiry time is unavailable.</StatusMessage>
      <CheckoutButton to="/">Back to Crypto Checkout</CheckoutButton>
    </CheckoutPage>
  )
}
