// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import { AppShell, Group, Text } from "@mantine/core";
import { lazy, Suspense } from "react";
import { Outlet, Route, Routes } from "react-router-dom";

const DevFindingsPage = import.meta.env.DEV
  ? lazy(() =>
      import("./pages/dev/DevFindingsPage").then((module) => ({
        default: module.DevFindingsPage,
      })),
    )
  : null;

import { AuthProvider, CallbackPage, ProtectedRoute, SignedOutPage, UserMenu } from "./auth";
import { ArticlePage } from "./pages/ArticlePage";
import { ArticlesPage } from "./pages/ArticlesPage";
import { AppLayout } from "./pages/AppLayout";
import { DigestSelectionPage } from "./pages/DigestSelectionPage";
import { DigestsListPage } from "./pages/DigestsListPage";
import { GlossaryEntryReviewPage } from "./pages/GlossaryEntryReviewPage";
import { GlossaryJournalPage } from "./pages/GlossaryJournalPage";
import { GlossaryWorkspacePage } from "./pages/GlossaryWorkspacePage";
import { MyActionsPage } from "./pages/MyActionsPage";
import { ReleaseGatePage } from "./pages/ReleaseGatePage";
import { NewArticlePage } from "./pages/NewArticlePage";
import { NotFound } from "./pages/NotFound";
import { InvitePage } from "./onboarding/InvitePage";
import { OnboardingPlaceholderPage } from "./onboarding/OnboardingPlaceholderPage";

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
          <Route path="/invite/:token" element={<InvitePage />} />
          {import.meta.env.DEV && DevFindingsPage ? (
            <Route
              path="/__dev/findings"
              element={
                <Suspense fallback={null}>
                  <DevFindingsPage />
                </Suspense>
              }
            />
          ) : null}
        </Route>
        <Route element={<ProtectedRoute />}>
          <Route element={<AppLayout />}>
            <Route path="/" element={<MyActionsPage />} />
            <Route path="/articles" element={<ArticlesPage />} />
            <Route path="/articles/new" element={<NewArticlePage />} />
            <Route path="/articles/:id" element={<ArticlePage />} />
            <Route path="/articles/:id/release-gate" element={<ReleaseGatePage />} />
            <Route path="/offices/:officeId/digests" element={<DigestsListPage />} />
            <Route
              path="/offices/:officeId/digests/:digestId"
              element={<DigestSelectionPage />}
            />
            <Route path="/offices/:officeId/glossary" element={<GlossaryWorkspacePage />} />
            <Route path="/offices/:officeId/glossary/journal" element={<GlossaryJournalPage />} />
            <Route path="/glossary-entries/:entryId/review" element={<GlossaryEntryReviewPage />} />
            <Route path="/onboarding" element={<OnboardingPlaceholderPage />} />
            <Route path="*" element={<NotFound />} />
          </Route>
        </Route>
      </Routes>
    </AuthProvider>
  );
}
