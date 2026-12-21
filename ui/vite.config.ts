import { defineConfig } from "vitest/config";
import { viteSingleFile } from "vite-plugin-singlefile";

// The Lambda serves one self-contained HTML page (UIHandler and UmlHandler), so everything,
// scripts and styles included, is inlined into dist/index.html. scripts/csp-hashes.mjs then
// records the hashes of the inline script and style for the Content-Security-Policy header.
//
// `npm run dev` serves the page with hot reload and forwards API calls to a local API server
// (see README: ./mvnw exec:java@local-api), which listens on port 8080 under the /plantuml stage.
const API_ROUTES = ["png", "img", "svg", "txt", "map", "check"];

export default defineConfig({
  plugins: [viteSingleFile({ removeViteModuleLoader: true })],
  build: {
    target: "es2023",
    outDir: "dist",
    emptyOutDir: true,
    modulePreload: false,
    reportCompressedSize: true,
  },
  server: {
    port: 5173,
    strictPort: true,
    proxy: Object.fromEntries(
      API_ROUTES.map((route) => [
        `/${route}/`,
        { target: "http://localhost:8080", rewrite: (path: string) => `/plantuml${path}` },
      ]),
    ),
  },
  test: {
    include: ["test/**/*.test.ts"],
    environment: "node",
  },
});
