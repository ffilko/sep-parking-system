export function formatEth(wei) {
  const digits = String(wei).padStart(19, '0')
  const decimals = digits.slice(-18).replace(/0+$/, '')
  return digits.slice(0, -18) + (decimals ? '.' + decimals : '')
}

export async function connectAccounts(change, provider = window.ethereum) {
  if (!provider?.isMetaMask) throw new Error('Open this page in a browser with MetaMask installed.')
  if (change) {
    await provider.request({ method: 'wallet_requestPermissions', params: [{ eth_accounts: {} }] })
  }
  return provider.request({ method: change ? 'eth_accounts' : 'eth_requestAccounts' })
}

export async function sendPayment(payment, from, provider = window.ethereum) {
  if (!provider?.isMetaMask) throw new Error('Open this page in a browser with MetaMask installed.')
  const rpc = (method, params = []) => provider.request({ method, params })
  const chainId = '0xaa36a7'
  if (payment.chainId !== 11155111) throw new Error('Only Sepolia is supported.')
  const authorized = async () => (await rpc('eth_accounts')).some(a => a.toLowerCase() === from.toLowerCase())
  if (!from || !(await authorized())) throw new Error('Reconnect your selected account in MetaMask.')
  if (from.toLowerCase() === payment.recipient.toLowerCase()) {
    throw new Error('Select your customer account in MetaMask.')
  }
  if (await rpc('eth_chainId') !== chainId) {
    await rpc('wallet_switchEthereumChain', [{ chainId }])
  }
  const value = BigInt(payment.wei)
  const transfer = { from, to: payment.recipient, value: '0x' + value.toString(16) }
  const [balance, gas, price] = await Promise.all([
    rpc('eth_getBalance', [from, 'pending']),
    rpc('eth_estimateGas', [transfer]),
    rpc('eth_gasPrice'),
  ])
  if (BigInt(balance) < value + BigInt(gas) * BigInt(price)) {
    throw new Error('Insufficient Sepolia ETH for this payment and the estimated network fee.')
  }
  if (await rpc('eth_chainId') !== chainId || !(await authorized())) {
    throw new Error('Account or network changed. Review the payment again.')
  }
  if (Date.now() >= Date.parse(payment.expiresAt)) throw new Error('Quote expired.')
  return rpc('eth_sendTransaction', [{ ...transfer, chainId }])
}
