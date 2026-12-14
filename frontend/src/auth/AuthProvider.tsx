// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { useQueryClient } from "@tanstack/react-query";
import {
  createContext,
  useCallback,
  useContext,
  useMemo,
  useState,
  useSyncExternalStore,
  type ReactNode,
} from "react";
import { useNavigate } from "react-router-dom";

import { logout as oauthLogout, startLogin } from "./oauth";
import { hasSession, subscribe } from "./tokenStore";

interface AuthContextValue {
  status: "authenticated" | "anonymous";
  login: (returnTo?: string) => Promise<void>;
  logout: () => Promise<void>;
  signedOut: boolean;
}

const AuthContext = createContext<AuthContextValue | null>(null);

function subscribeSession(onStoreChange: () => void): () => void {
  return subscribe(onStoreChange);
}

function getSessionSnapshot(): boolean {
  return hasSession();
}

export function AuthProvider({ children }: { children: ReactNode }) {
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const [signedOut, setSignedOut] = useState(false);
  const authenticated = useSyncExternalStore(subscribeSession, getSessionSnapshot, getSessionSnapshot);

  const login = useCallback(async (returnTo = "/") => {
    setSignedOut(false);
    await startLogin(returnTo);
  }, []);

  const logout = useCallback(async () => {
    // Leave the protected routes first: once the tokens are cleared they would start a new sign-in.
    setSignedOut(true);
    void navigate("/signed-out", { replace: true });
    await oauthLogout();
    queryClient.clear();
  }, [navigate, queryClient]);

  const value = useMemo<AuthContextValue>(
    () => ({
      status: authenticated ? "authenticated" : "anonymous",
      login,
      logout,
      signedOut,
    }),
    [authenticated, login, logout, signedOut],
  );

  return <AuthContext.Provider value={value}>{children}</AuthContext.Provider>;
}

export function useAuth(): AuthContextValue {
  const value = useContext(AuthContext);
  if (!value) {
    throw new Error("useAuth must be used within AuthProvider");
  }
  return value;
}
