import { CheckoutButton, CheckoutPage } from '../components/CheckoutPage.jsx'

export default function NotFoundPage() {
  return (
    <CheckoutPage
      title="Page not found"
      description="Check the link or open the payment page from your parking order."
    >
      <CheckoutButton to="/">Back to Crypto Checkout</CheckoutButton>
    </CheckoutPage>
  )
}
