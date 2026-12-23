// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

// Side-effect CSS imports (e.g. the vendored BPMN editor stylesheet, Track 7).
// Lives under src/main/frontend because the Docker build does not copy backend/types.d.ts.
declare module '*.css' {}
