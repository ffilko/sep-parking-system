import test from 'node:test'
import assert from 'node:assert/strict'
import { connectAccounts, formatEth, sendPayment } from '../src/wallet.js'

const payer = '0x' + 'c'.repeat(40)
const payment = {
  chainId: 11155111, recipient: '0x' + 'a'.repeat(40), data: '0x' + 'b'.repeat(32),
  wei: '10000000000000001', expiresAt: '2099-01-01T00:00:00Z',
}

function provider(balance) {
  let network = '0x1'
  const sent = []
  const account = '0x' + 'c'.repeat(40)
  return {
    isMetaMask: true, sent,
    async request({ method, params }) {
      switch (method) {
        case 'eth_requestAccounts':
        case 'eth_accounts': return [account]
        case 'eth_chainId': return network
        case 'wallet_switchEthereumChain': network = params[0].chainId; return null
        case 'eth_getBalance': return balance
        case 'eth_estimateGas': assert.equal('data' in params[0], false); return '0x5400'
        case 'eth_gasPrice': return '0x10'
        case 'eth_sendTransaction': sent.push(params[0]); return '0x' + '1'.repeat(64)
        default: throw new Error(method)
      }
    },
  }
}

test('switches to Sepolia and sends exact wei without internal-account calldata', async () => {
  const wallet = provider('0xffffffffffffffff')
  await sendPayment(payment, payer, wallet)
  assert.equal(formatEth(payment.wei), '0.010000000000000001')
  assert.equal(wallet.sent.length, 1)
  assert.equal(wallet.sent[0].chainId, '0xaa36a7')
  assert.equal('data' in wallet.sent[0], false)
  assert.equal(wallet.sent[0].to, payment.recipient)
  assert.equal(BigInt(wallet.sent[0].value), BigInt(payment.wei))
})

test('does not send when the balance cannot cover gas or the quote expired', async () => {
  const wallet = provider(payment.wei)
  await assert.rejects(sendPayment(payment, payer, wallet), /Insufficient/)
  const funded = provider('0xffffffffffffffff')
  await assert.rejects(sendPayment({ ...payment, expiresAt: '2000-01-01' }, payer, funded), /expired/)
  assert.equal(wallet.sent.length + funded.sent.length, 0)
})

test('choosing a different account requests permissions without sending a payment', async () => {
  const calls = []
  const list = await connectAccounts(true, { isMetaMask: true, request: async ({ method }) => {
    calls.push(method)
    return [payer]
  } })
  assert.deepEqual(calls, ['wallet_requestPermissions', 'eth_accounts'])
  assert.deepEqual(list, [payer])
})

test('uses the selected authorized account and rejects a revoked account', async () => {
  const wallet = provider('0xffffffffffffffff')
  const other = '0x' + 'd'.repeat(40)
  await assert.rejects(sendPayment(payment, other, wallet), /Reconnect/)
  const rpc = wallet.request
  wallet.request = args => args.method === 'eth_accounts' ? [payer, other] : rpc(args)
  await sendPayment(payment, other, wallet)
  assert.equal(wallet.sent.length, 1)
  assert.equal(wallet.sent[0].from, other)
})
