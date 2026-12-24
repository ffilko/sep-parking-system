import { CheckoutButton, CheckoutPage, StatusMessage } from '../components/CheckoutPage.jsx'

export default function PaymentResultPage() {
  return (
    <CheckoutPage
      title="Payment result"
      description="Check your parking order for the latest payment status."
    >
      <StatusMessage>Payment result is unavailable.</StatusMessage>
      <CheckoutButton to="/">Back to Crypto Checkout</CheckoutButton>
    </CheckoutPage>
  )
}
