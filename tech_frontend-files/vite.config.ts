import { defineConfig } from 'vite'
import react from '@vitejs/plugin-react'

// https://vite.dev/config/
export default defineConfig({
  plugins: [react()],
  build: {
    target: ['chrome75', 'es2018'],
    cssTarget: 'chrome75'
  },
  server: {
    host: '0.0.0.0',
    port: 5173,
    strictPort: true,
    proxy: {
      '/api': {
        target: 'https://erp-api.neurolinx.in',
        changeOrigin: true,
        secure: false
      }
    },
    watch: {
      ignored: ['**/erp-api/**', '**/target/**', '**/.git/**', '**/dist/**']
    }
  }
})
