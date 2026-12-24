import { CheckoutButton, CheckoutPage, StatusMessage } from '../components/CheckoutPage.jsx'

export default function ProcessingPage() {
  return (
    <CheckoutPage
      title="Payment confirmation"
      description="Check your wallet activity before sending another payment."
    >
      <StatusMessage>Confirmation status is unavailable.</StatusMessage>
      <CheckoutButton to="/">Back to Crypto Checkout</CheckoutButton>
    </CheckoutPage>
  )
}
