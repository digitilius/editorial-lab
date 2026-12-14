// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import "@testing-library/jest-dom/vitest";

import { cleanup } from "@testing-library/react";
import { afterEach, vi } from "vitest";

// Node's Request rejects relative URLs, browsers resolve them against the page origin.
// Also resolve URL/Request inputs whose url is relative (openapi-fetch can build those).
class BrowserRequest extends Request {
  constructor(input: RequestInfo | URL, init?: RequestInit) {
    let resolved: RequestInfo | URL = input;
    if (typeof input === "string") {
      resolved = new URL(input, "http://localhost:5173");
    } else if (input instanceof URL) {
      resolved = new URL(input.toString(), "http://localhost:5173");
    } else if (input instanceof Request && input.url.startsWith("/")) {
      resolved = new URL(input.url, "http://localhost:5173");
    }

    const body = init?.body;
    // Work around jsdom/Vitest bug reading FormData blob bytes during Request construction.
    if (body instanceof FormData) {
      const rest: RequestInit = { ...init };
      delete rest.body;
      super(resolved, rest);
      const formData = body;
      Object.defineProperty(this, "formData", {
        value: async () => formData,
        configurable: true,
      });
      Object.defineProperty(this, "clone", {
        value: () => new BrowserRequest(resolved, init),
        configurable: true,
      });
      Object.defineProperty(this, "text", {
        value: async () => "[multipart form-data]",
        configurable: true,
      });
      return;
    }

    super(resolved, init);
  }
}

vi.stubGlobal("Request", BrowserRequest);

if (typeof window.matchMedia !== "function") {
  Object.defineProperty(window, "matchMedia", {
    writable: true,
    value: (query: string) => ({
      matches: false,
      media: query,
      onchange: null,
      addListener: () => {},
      removeListener: () => {},
      addEventListener: () => {},
      removeEventListener: () => {},
      dispatchEvent: () => false,
    }),
  });
}

class ResizeObserverStub {
  observe() {}
  unobserve() {}
  disconnect() {}
}

if (typeof window.ResizeObserver !== "function") {
  Object.defineProperty(window, "ResizeObserver", {
    writable: true,
    value: ResizeObserverStub,
  });
}

// Mantine Combobox/Select calls scrollIntoView on options in jsdom.
if (typeof window.HTMLElement.prototype.scrollIntoView !== "function") {
  window.HTMLElement.prototype.scrollIntoView = () => {};
}

afterEach(() => {
  cleanup();
});
