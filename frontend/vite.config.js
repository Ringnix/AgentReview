import { defineConfig, loadEnv } from 'vite'
import vue from '@vitejs/plugin-vue'

export default defineConfig(({ mode }) => {
  const env = loadEnv(mode, process.cwd(), '')
  const api = { target: env.AGENTREVIEW_API_TARGET || 'http://127.0.0.1:8080', changeOrigin: true }
  return {
    plugins: [vue()],
    server: { proxy: { '/api': api } },
    preview: { proxy: { '/api': api } },
  }
})
