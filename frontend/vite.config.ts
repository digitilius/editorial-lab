// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import react from "@vitejs/plugin-react";
import { defineConfig } from "vitest/config";

// The backend runs on 8090 in the local compose stack (deploy/compose.yaml).
const backendUrl = process.env.EDITORIAL_LAB_BACKEND ?? "http://localhost:8090";

export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    strictPort: true,
    proxy: {
      // changeOrigin stays false so the backend sees the SPA origin in the Host header.
      "/api": { target: backendUrl, changeOrigin: false },
      "/oauth2": {
        target: backendUrl,
        changeOrigin: false,
        // The SPA owns /oauth2/callback; only real authorization-server paths are proxied.
        bypass(req) {
          if (req.url?.startsWith("/oauth2/callback")) {
            return "/index.html";
          }
        },
      },
      "/.well-known": { target: backendUrl, changeOrigin: false },
      // The authorization server login page (GET and POST) lives on the backend.
      "/as-login": { target: backendUrl, changeOrigin: false },
      "/files": { target: backendUrl, changeOrigin: false },
    },
  },
  test: {
    environment: "jsdom",
    setupFiles: "src/test/setup.ts",
    globals: false,
    css: false,
  },
});
