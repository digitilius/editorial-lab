// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { AppShell, Group, Text } from "@mantine/core";
import { Route, Routes } from "react-router-dom";

import { AuthProvider, CallbackPage, ProtectedRoute, SignedOutPage, UserMenu } from "./auth";
import { ArticleStubPage } from "./pages/ArticleStubPage";
import { Home } from "./pages/Home";
import { NewArticlePage } from "./pages/NewArticlePage";
import { NotFound } from "./pages/NotFound";

export function App() {
  return (
    <AuthProvider>
      <AppShell header={{ height: 56 }} padding="md">
        <AppShell.Header>
          <Group h="100%" px="md" justify="space-between">
            <Text fw={700} size="lg">
              Editorial Lab
            </Text>
            <UserMenu />
          </Group>
        </AppShell.Header>
        <AppShell.Main>
          <Routes>
            <Route path="/oauth2/callback" element={<CallbackPage />} />
            <Route path="/signed-out" element={<SignedOutPage />} />
            <Route element={<ProtectedRoute />}>
              <Route path="/" element={<Home />} />
              <Route path="/articles/new" element={<NewArticlePage />} />
              <Route path="/articles/:id" element={<ArticleStubPage />} />
              <Route path="*" element={<NotFound />} />
            </Route>
          </Routes>
        </AppShell.Main>
      </AppShell>
    </AuthProvider>
  );
}
