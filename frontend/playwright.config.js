import { defineConfig } from '@playwright/test'
export default defineConfig({
  testDir: './tests/e2e',
  workers: 1,
  fullyParallel: false,
  reporter: 'list',
  outputDir: '../.runtime/playwright',
  use: { baseURL: process.env.APP_URL || 'http://127.0.0.1:5173', headless: true, viewport: {width:1440,height:1000},
    launchOptions: process.env.PLAYWRIGHT_CHROMIUM_EXECUTABLE_PATH ? {executablePath:process.env.PLAYWRIGHT_CHROMIUM_EXECUTABLE_PATH} : {channel:'msedge'} }
})
