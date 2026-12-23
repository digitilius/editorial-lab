# Vendored npm packages

## `@digitilius/flowable-bpmn-editor` 0.1.0

- **Source:** [digitilius/flowable-bpmn-editor](https://github.com/digitilius/flowable-bpmn-editor), commit `de57afe`, package `packages/editor`.
- **Artifact:** `digitilius-flowable-bpmn-editor-0.1.0.tgz` (output of `npm pack` in `packages/editor` after build).
- **SHA-256:** `8448f5550e0fe34582c3984d331a96a0157c086c95cdd37c4d2129c58ec36869`
- **License:** Apache-2.0 (tarball includes `LICENSE` and `NOTICE`). Application code remains AGPL-3.0-only.

### Update procedure

1. Build a new tarball from the editor monorepo (`npm run build -w packages/editor`, then `cd packages/editor && npm pack`).
2. Replace `digitilius-flowable-bpmn-editor-0.1.0.tgz`, update this README (version, commit, SHA-256).
3. Bump the `file:vendor/...` reference in `backend/package.json` if the version changes.
4. Run `cd backend && npm install` and commit `package.json` with `package-lock.json`.
5. Re-run a production Vaadin build (`bootJar -Pvaadin.productionMode=true`) and verify the bundle includes editor assets.
