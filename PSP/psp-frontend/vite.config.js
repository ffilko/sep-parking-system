import { readFileSync } from 'node:fs'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'
import basicSsl from '@vitejs/plugin-basic-ssl'

const proxyTarget = process.env.SEP_PROXY_TARGET
const pfx = process.env.SEP_TLS_PFX

export default defineConfig({
  plugins: [react(), ...(pfx ? [] : [basicSsl()])],
  server: {
    host: process.env.SEP_LISTEN_HOST,
    port: 5174,
    ...(pfx ? {
      https: { pfx: readFileSync(pfx), passphrase: process.env.SEP_TLS_PASSWORD },
    } : {}),
    proxy: {
      '/api': {
        target: proxyTarget ?? 'https://localhost:8443',
        changeOrigin: true,
        secure: Boolean(proxyTarget),
      },
    },
  },
})
