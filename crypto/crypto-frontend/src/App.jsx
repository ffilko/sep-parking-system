import { Route, Routes } from 'react-router-dom'
import CheckoutLayout from './components/CheckoutLayout.jsx'
import HomePage from './pages/HomePage.jsx'
import CryptoPaymentPage from './pages/CryptoPaymentPage.jsx'
import ProcessingPage from './pages/ProcessingPage.jsx'
import PaymentResultPage from './pages/PaymentResultPage.jsx'
import PaymentExpiredPage from './pages/PaymentExpiredPage.jsx'
import NotFoundPage from './pages/NotFoundPage.jsx'

export default function App() {
  return (
    <CheckoutLayout>
      <Routes>
        <Route path="/" element={<HomePage />} />
        <Route path="/pay/:token">
          <Route index element={<CryptoPaymentPage />} />
          <Route path="processing" element={<ProcessingPage />} />
          <Route path="result" element={<PaymentResultPage />} />
          <Route path="expired" element={<PaymentExpiredPage />} />
        </Route>
        <Route path="*" element={<NotFoundPage />} />
      </Routes>
    </CheckoutLayout>
  )
}
