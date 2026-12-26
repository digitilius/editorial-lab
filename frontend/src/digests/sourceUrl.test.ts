// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { describe, expect, it } from "vitest";

import { isSafeHttpUrl, sourceHostname } from "./sourceUrl";

describe("sourceHostname", () => {
  it("returns hostname without www", () => {
    expect(sourceHostname("https://example.com/path")).toBe("example.com");
    expect(sourceHostname("https://www.bpms.ru/foo")).toBe("bpms.ru");
  });

  it("falls back to input on invalid URL", () => {
    expect(sourceHostname("not-a-url")).toBe("not-a-url");
  });
});

describe("isSafeHttpUrl", () => {
  it("accepts http and https", () => {
    expect(isSafeHttpUrl("https://example.com")).toBe(true);
    expect(isSafeHttpUrl("http://example.com")).toBe(true);
  });

  it("rejects javascript and data", () => {
    expect(isSafeHttpUrl("javascript:alert(1)")).toBe(false);
    expect(isSafeHttpUrl("data:text/html,hi")).toBe(false);
  });

  it("rejects missing or invalid values", () => {
    expect(isSafeHttpUrl(undefined)).toBe(false);
    expect(isSafeHttpUrl("")).toBe(false);
    expect(isSafeHttpUrl("not-a-url")).toBe(false);
  });
});