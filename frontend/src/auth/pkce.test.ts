// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { describe, expect, it } from "vitest";

import { createCodeChallenge, createCodeVerifier, createState } from "./pkce";

describe("pkce", () => {
  it("matches the RFC 7636 S256 example", async () => {
    const verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";
    const challenge = await createCodeChallenge(verifier);
    expect(challenge).toBe("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM");
  });

  it("creates a base64url verifier of the expected length and charset", () => {
    const verifier = createCodeVerifier();
    expect(verifier).toMatch(/^[A-Za-z0-9_-]+$/);
    // 32 random bytes -> 43 base64url chars without padding.
    expect(verifier).toHaveLength(43);
  });

  it("creates different states per call", () => {
    expect(createState()).not.toBe(createState());
  });
});
