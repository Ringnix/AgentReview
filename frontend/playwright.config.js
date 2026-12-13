import { defineConfig, devices } from '@playwright/test'

const baseURL = 'http://127.0.0.1:5178'
export default defineConfig({
  testDir: './tests',
  timeout: 55_000,
  expect: { timeout: 10_000 },
  use: {
    ...devices['Desktop Chrome'],
    baseURL,
    channel: process.env.PLAYWRIGHT_CHANNEL || undefined,
    trace: 'retain-on-failure',
  },
  webServer: {
    command: 'npm run dev -- --host 127.0.0.1 --port 5178 --strictPort',
    url: baseURL,
    reuseExistingServer: false,
  },
})
