// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

/**
 * Resolve hook: retry failed relative specifiers without an extension by appending ".ts".
 */
export async function resolve(specifier, context, nextResolve) {
  try {
    return await nextResolve(specifier, context);
  } catch (error) {
    if (
      error instanceof Error &&
      'code' in error &&
      error.code === 'ERR_MODULE_NOT_FOUND' &&
      specifier.startsWith('.') &&
      !specifier.endsWith('.ts') &&
      !specifier.endsWith('.tsx') &&
      !specifier.endsWith('.js') &&
      !specifier.endsWith('.mjs')
    ) {
      return nextResolve(`${specifier}.ts`, context);
    }
    throw error;
  }
}
