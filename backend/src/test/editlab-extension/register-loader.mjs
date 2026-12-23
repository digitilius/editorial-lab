// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { register } from 'node:module';

register(new URL('./ts-extension-loader.mjs', import.meta.url));
