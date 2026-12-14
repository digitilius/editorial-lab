// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { AppShell, Group, Text } from "@mantine/core";
import { Outlet, Route, Routes } from "react-router-dom";

import { AuthProvider, CallbackPage, ProtectedRoute, SignedOutPage, UserMenu } from "./auth";
import { ArticleStubPage } from "./pages/ArticleStubPage";
import { ArticlesPage } from "./pages/ArticlesPage";
import { AppLayout } from "./pages/AppLayout";
import { MyActionsPage } from "./pages/MyActionsPage";
import { NewArticlePage } from "./pages/NewArticlePage";
import { NotFound } from "./pages/NotFound";

function PublicLayout() {
  return (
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
        <Outlet />
      </AppShell.Main>
    </AppShell>
  );
}

export function App() {
  return (
    <AuthProvider>
      <Routes>
        <Route element={<PublicLayout />}>
          <Route path="/oauth2/callback" element={<CallbackPage />} />
          <Route path="/signed-out" element={<SignedOutPage />} />
        </Route>
        <Route element={<ProtectedRoute />}>
          <Route element={<AppLayout />}>
            <Route path="/" element={<MyActionsPage />} />
            <Route path="/articles" element={<ArticlesPage />} />
            <Route path="/articles/new" element={<NewArticlePage />} />
            <Route path="/articles/:id" element={<ArticleStubPage />} />
            <Route path="*" element={<NotFound />} />
          </Route>
        </Route>
      </Routes>
    </AuthProvider>
  );
}
