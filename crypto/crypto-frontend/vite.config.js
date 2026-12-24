import process from 'node:process'
import { readFileSync } from 'node:fs'
import react from '@vitejs/plugin-react'
import { defineConfig } from 'vite'

const pfx = process.env.SEP_TLS_PFX

export default defineConfig({
  plugins: [react()],
  server: {
    host: process.env.SEP_LISTEN_HOST ?? 'localhost',
    port: 5176,
    strictPort: true,
    ...(pfx ? {
      https: { pfx: readFileSync(pfx), passphrase: process.env.SEP_TLS_PASSWORD },
    } : {}),
    proxy: {
      '/api': {
        target: process.env.SEP_PROXY_TARGET ?? 'http://127.0.0.1:8446',
        changeOrigin: true,
      },
    },
  },
})
