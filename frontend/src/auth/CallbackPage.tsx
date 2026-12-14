// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { Alert, Button, Center, Loader, Stack, Text } from "@mantine/core";
import { useEffect, useState } from "react";
import { useLocation, useNavigate } from "react-router-dom";

import { useAuth } from "./AuthProvider";
import { AuthError, completeLogin } from "./oauth";

const completionBySearch = new Map<string, Promise<string>>();

function completeLoginOnce(search: string): Promise<string> {
  const existing = completionBySearch.get(search);
  if (existing) {
    return existing;
  }
  const promise = completeLogin(search).finally(() => {
    completionBySearch.delete(search);
  });
  completionBySearch.set(search, promise);
  return promise;
}

export function CallbackPage() {
  const location = useLocation();
  const navigate = useNavigate();
  const { login } = useAuth();
  const [errorCode, setErrorCode] = useState<string | null>(null);

  useEffect(() => {
    let active = true;
    void completeLoginOnce(location.search)
      .then((returnTo) => {
        if (active) {
          void navigate(returnTo, { replace: true });
        }
      })
      .catch((error: unknown) => {
        if (active) {
          setErrorCode(error instanceof AuthError ? error.code : "unknown_error");
        }
      });
    return () => {
      active = false;
    };
  }, [location.search, navigate]);

  if (errorCode) {
    return (
      <Center mih={240}>
        <Stack gap="md" maw={480}>
          <Alert color="red" title="Не удалось войти">
            {errorCode}
          </Alert>
          <Button onClick={() => void login("/")}>Войти снова</Button>
        </Stack>
      </Center>
    );
  }

  return (
    <Center mih={200}>
      <Stack align="center" gap="sm">
        <Loader />
        <Text c="dimmed">Завершаем вход…</Text>
      </Stack>
    </Center>
  );
}
