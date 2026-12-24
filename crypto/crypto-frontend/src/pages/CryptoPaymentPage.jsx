import { CheckoutButton, CheckoutPage, StatusMessage } from '../components/CheckoutPage.jsx'

export default function CryptoPaymentPage() {
  return (
    <CheckoutPage
      title="Pay with Ethereum"
      description="Open the payment link from your parking order to review the amount and recipient."
    >
      <StatusMessage>Payment details are unavailable.</StatusMessage>
      <CheckoutButton to="/">Back to Crypto Checkout</CheckoutButton>
    </CheckoutPage>
  )
}
