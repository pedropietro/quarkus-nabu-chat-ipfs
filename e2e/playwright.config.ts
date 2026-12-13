import { defineConfig, devices } from '@playwright/test';
import { existsSync } from 'node:fs';
import { resolve } from 'node:path';

/**
 * Starts two nabu-chat nodes, A and B, on loopback and drives their web UIs.
 *
 * The nodes run the packaged app: `target/quarkus-app/quarkus-run.jar` after `./mvnw package`,
 * or the executable named by NABU_CHAT_E2E_APP (for instance the native runner).
 * They start with a fresh identity, no IPFS bootstrap and no DHT, so they only meet each other.
 */
export const nodeA = { http: 8181, swarm: 4181 };
export const nodeB = { http: 8182, swarm: 4182 };

const jar = resolve(__dirname, '../target/quarkus-app/quarkus-run.jar');
const app = process.env.NABU_CHAT_E2E_APP;
const command = app ? resolve(app) : `java -jar ${jar}`;
if (!app && !existsSync(jar)) {
  throw new Error(`Run ./mvnw package first: ${jar} not found`);
}

function server(node: { http: number; swarm: number }) {
  return {
    command,
    url: `http://localhost:${node.http}/q/health/ready`,
    reuseExistingServer: false,
    timeout: 60_000,
    env: {
      QUARKUS_HTTP_PORT: String(node.http),
      NABU_CHAT_SWARM_PORT: String(node.swarm),
      NABU_CHAT_IDENTITY_PERSIST: 'false',
      NABU_CHAT_DISCOVERY_DHT_ENABLED: 'false',
      QUARKUS_IPFS_BOOTSTRAP_ADDRESSES: '',
    },
  };
}

export default defineConfig({
  testDir: './tests',
  // Both nodes are shared by every test, so the tests run one at a time, in order.
  fullyParallel: false,
  workers: 1,
  forbidOnly: !!process.env.CI,
  retries: 0,
  reporter: 'list',
  timeout: 60_000,
  expect: { timeout: 15_000 },
  use: {
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
  },
  projects: [
    {
      name: 'chromium',
      use: {
        ...devices['Desktop Chrome'],
        launchOptions: process.env.PW_CHROMIUM_PATH
          ? { executablePath: process.env.PW_CHROMIUM_PATH }
          : {},
      },
    },
  ],
  webServer: [server(nodeA), server(nodeB)],
});
