import react from '@vitejs/plugin-react'
import { defineConfig, loadEnv } from 'vite'

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '')
  return {
    plugins: [react()],
    cacheDir: process.env.VITE_CACHE_DIR || '/tmp/diplom-vite-cache',
    server: {
      proxy: {
        '/api': {
          target: env.VITE_BACKEND_ORIGIN || 'http://localhost:8080',
          changeOrigin: true,
        },
      },
    },
  }
})
