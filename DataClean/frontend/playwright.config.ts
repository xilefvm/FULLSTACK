import { defineConfig, devices } from '@playwright/test';

// The tests run against a DataClean stack that is already up (Docker Compose or `mvn spring-boot:run`).
// E2E_BASE_URL defaults to the Compose port; E2E_PASSWORD has no default, like the API itself.
const password = process.env['E2E_PASSWORD'];
if (!password) {
  throw new Error('Set E2E_PASSWORD (and optionally E2E_USER, E2E_BASE_URL) to run the end-to-end tests.');
}

export default defineConfig({
  testDir: 'e2e',
  fullyParallel: false,
  workers: 1,
  timeout: 60_000,
  reporter: [['list']],
  use: {
    baseURL: process.env['E2E_BASE_URL'] ?? 'http://127.0.0.1:8080',
    httpCredentials: {username: process.env['E2E_USER'] ?? 'admin', password},
    trace: 'retain-on-failure',
  },
  projects: [{name: 'chromium', use: {...devices['Desktop Chrome']}}],
});
