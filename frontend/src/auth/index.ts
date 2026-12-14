// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { setAccessTokenProvider, setUnauthorizedHandler } from "../api/client";
import { getValidAccessToken, recoverAccessToken } from "./oauth";

export { AuthProvider, useAuth } from "./AuthProvider";
export { CallbackPage } from "./CallbackPage";
export { ProtectedRoute } from "./ProtectedRoute";
export { SignedOutPage } from "./SignedOutPage";
export { UserMenu } from "./UserMenu";
export { useMe } from "./useMe";

export function installAuth(): void {
  setAccessTokenProvider(getValidAccessToken);
  setUnauthorizedHandler(recoverAccessToken);
}
