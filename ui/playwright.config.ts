import { defineConfig, devices } from "@playwright/test";
import path from "node:path";

// End-to-end tests against the real Lambda handlers, served by the local API server from the
// Maven build (run ./mvnw package first). The page gets the same headers as in production,
// including the Content-Security-Policy.
// With E2E_BASE_URL (a deployed stage such as https://abc.execute-api.eu-north-1.amazonaws.com/plantuml/)
// the same tests run against that deployment instead, and no local server is started.
const remoteBaseURL = process.env.E2E_BASE_URL?.replace(/\/?$/, "/");
const port = Number(process.env.E2E_PORT ?? 8787);
const java = process.env.JAVA_HOME ? path.join(process.env.JAVA_HOME, "bin", "java") : "java";
const classpath = ["classes", "test-classes", "dependency/*"].map((entry) => path.join("..", "target", entry)).join(path.delimiter);
// Use an installed Chromium instead of the one Playwright downloads (npx playwright install chromium).
const executablePath = process.env.PLAYWRIGHT_CHROMIUM_PATH;

export default defineConfig({
  testDir: "e2e",
  fullyParallel: true,
  forbidOnly: Boolean(process.env.CI),
  retries: process.env.CI ? 1 : 0,
  reporter: process.env.CI ? [["list"], ["html", { open: "never" }]] : "list",
  use: {
    baseURL: remoteBaseURL ?? `http://localhost:${port}/plantuml/`,
    // Traces only for a failing test on its retry in CI (uploaded as a build artifact).
    trace: process.env.CI ? "on-first-retry" : "off",
  },
  projects: [
    {
      name: "chromium",
      use: { ...devices["Desktop Chrome"], ...(executablePath ? { launchOptions: { executablePath } } : {}) },
    },
  ],
  webServer: remoteBaseURL ? [] : {
    command: `"${java}" -cp "${classpath}" com.nitor.plantuml.contract.LocalApiServer ${port}`,
    url: `http://localhost:${port}/plantuml/`,
    reuseExistingServer: !process.env.CI,
    timeout: 60_000,
  },
});
