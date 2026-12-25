export default function CheckoutLayout({ children }) {
  return (
    <>
      <header className="site-header">
        <div className="site-header-inner">
          <span className="site-mark" aria-hidden="true">P</span>
          <strong>Parking Service</strong>
          <span className="network">Sepolia Testnet</span>
        </div>
      </header>
      <main className="checkout">
        <section className="payment-card" aria-labelledby="page-title">
          <div className="asset">
            <svg width="22" height="34" viewBox="0 0 22 34" aria-hidden="true">
              <path fill="#935474" d="M11 0 0 18l11-5z" />
              <path fill="#682240" d="M11 0v13l11 5z" />
              <path fill="#77324f" d="M0 18l11 6V13z" />
              <path fill="#431126" d="M22 18l-11 6V13z" />
              <path fill="#935474" d="M0 20l11 14v-8z" />
              <path fill="#682240" d="M22 20 11 34v-8z" />
            </svg>
            Ethereum
          </div>
          {children}
        </section>
        <p className="test-note">Test network only. Use Sepolia ETH.</p>
      </main>
    </>
  )
}
