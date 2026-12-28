// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

import {
  Alert,
  Box,
  Button,
  Center,
  Checkbox,
  Group,
  Loader,
  SegmentedControl,
  Stack,
  Tabs,
  Text,
  Title,
} from "@mantine/core";
import { useMediaQuery } from "@mantine/hooks";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import type { Editor } from "@tiptap/core";
import {
  useCallback,
  useEffect,
  useLayoutEffect,
  useMemo,
  useRef,
  useState,
} from "react";
import { useLocation, useParams } from "react-router-dom";

import { apiClient } from "../api/client";
import { queryKeys } from "../api/queryKeys";
import { ApiError, unwrap } from "../api/problem";
import type { components } from "../api/schema";
import { useMe } from "../auth/useMe";
import { isSoloMode } from "../office/workMode";
import { ActionPanelHeader } from "../articles/ActionPanelHeader";
import { ReleaseGateLink } from "../articles/ReleaseGateLink";
import { CommitVersionButton } from "../articles/CommitVersionButton";
import { isTranslationArticle } from "../articles/isTranslationArticle";
import { TranslationOriginalColumn } from "../articles/TranslationOriginalColumn";
import type { ChatOutboundRequest } from "../articles/ChatPanel";
import { WriterAssignmentPanel } from "../articles/WriterAssignmentPanel";
import { WriterWorkspacePanel } from "../articles/WriterWorkspacePanel";
import {
  extractWriterAttachedSelection,
  type WriterAttachedSelection,
} from "../articles/writerSelection";
import { DraftSaveStatus } from "../articles/DraftSaveStatus";
import { getDraft, useDraftAutosave, type Draft } from "../articles/useDraftAutosave";
import { VersionsPanel } from "../articles/VersionsPanel";
import { ArticleEditor } from "../editor/ArticleEditor";
import { ChecksPassportPanel, passportHasActiveRuns } from "../findings/ChecksPassportPanel";
import { getPassport } from "../findings/findingsApi";
import type { FindingLivePresentation } from "../findings/findingDecorations";
import { activateFindingInEditor, isFindingNavigable } from "../findings/findingSelection";
import { applyBatchAutoFixes, planBatchAutoFixes } from "../findings/autoFix";
import { CreateFindingModal } from "../findings/CreateFindingModal";
import { extractSelectionAnchor } from "../findings/selectionAnchor";
import { GlossaryFindingFooter } from "../glossary/GlossaryFindingFooter";
import { FindingAutoFixControl } from "../findings/FindingAutoFixControl";
import { FindingDecisionControls } from "../findings/FindingDecisionControls";
import { FindingDiscussionThread } from "../findings/FindingDiscussionThread";
import {
  canRememberForArticle,
  canRememberInOffice,
  isFindingOpenForDecision,
} from "../findings/findingDecisionUtils";
import { FindingMarginList, groupMarginFindings } from "../findings/FindingMarginList";
import { FindingsBatchBar } from "../findings/FindingsBatchBar";
import { FindingsFilterBar } from "../findings/FindingsFilterBar";
import { decideFindingsBatch, listFindings, type Finding } from "../findings/findingsApi";
import type { FindingSeverity, FindingType } from "../findings/findingsSource";
import type { TrackedAnchor } from "../findings/liveAnchorTracking";
import {
  FINDINGS_MARGIN_NARROW_MEDIA,
  partitionAnchoredMarginFindings,
  useCardHeightMap,
  useFindingMarginLayout,
} from "../findings/marginCardLayout";
import { filterPrototypeFindings } from "../findings/prototypeFindingsFilter";

interface ArticleLocationState {
  importWarnings?: string[];
}

const EMPTY_FINDINGS: readonly Finding[] = [];

function AssignmentArticleShell({
  articleId,
  article,
  warnings,
}: {
  articleId: string;
  article: components["schemas"]["Article"];
  warnings: string[];
}) {
  return (
    <Stack gap="md" maw={960}>
      <Group justify="space-between" align="flex-start" wrap="wrap">
        <div>
          <Title order={2}>{article.title}</Title>
          <Text c="dimmed">{article.office.name}</Text>
        </div>
        <ActionPanelHeader articleId={articleId} />
      </Group>
      {warnings.length > 0 && (
        <Alert color="yellow" title="Предупреждения импорта">
          <Stack gap={4}>
            {warnings.map((warning, index) => (
              <Text key={`${index}-${warning}`} size="sm">
                {warning}
              </Text>
            ))}
          </Stack>
        </Alert>
      )}
      <Tabs defaultValue="writer" keepMounted>
        <Tabs.List>
          <Tabs.Tab value="writer">Писатель</Tabs.Tab>
          <Tabs.Tab value="versions">Версии</Tabs.Tab>
          <Tabs.Tab value="checks">Проверки</Tabs.Tab>
        </Tabs.List>
        <Tabs.Panel value="writer" pt="md">
          <WriterAssignmentPanel article={article} />
        </Tabs.Panel>
        <Tabs.Panel value="versions" pt="md">
          <VersionsPanel articleId={articleId} />
        </Tabs.Panel>
        <Tabs.Panel value="checks" pt="md">
          <ChecksPassportPanel articleId={articleId} />
        </Tabs.Panel>
      </Tabs>
    </Stack>
  );
}

function ArticleWorkspace({
  articleId,
  article,
  initialDraft,
  warnings,
}: {
  articleId: string;
  article: components["schemas"]["Article"];
  initialDraft: Draft;
  warnings: string[];
}) {
  const autosave = useDraftAutosave({ articleId, initialDraft, editable: article.canEdit });
  const queryClient = useQueryClient();
  const meQuery = useMe();
  const findingsQuery = useQuery({
    queryKey: queryKeys.findingsAll(articleId),
    queryFn: () => listFindings(articleId),
  });

  const [articleMode, setArticleMode] = useState<"work" | "read">("work");
  const [showAllStatuses, setShowAllStatuses] = useState(false);
  const [typeFilter, setTypeFilter] = useState<FindingType | null>(null);
  const [severityFilter, setSeverityFilter] = useState<FindingSeverity | null>(null);
  const [livePresentation, setLivePresentation] = useState<
    ReadonlyMap<string, FindingLivePresentation>
  >(() => new Map());
  const [tracked, setTracked] = useState<readonly TrackedAnchor[]>([]);
  const [selectedFindingId, setSelectedFindingId] = useState<string | null>(null);
  const [editor, setEditor] = useState<Editor | null>(null);
  const [layoutRoot, setLayoutRoot] = useState<HTMLDivElement | null>(null);
  const [laneRoot, setLaneRoot] = useState<HTMLDivElement | null>(null);
  const [batchSelected, setBatchSelected] = useState<Set<string>>(() => new Set());
  const [autoFixBatchSummary, setAutoFixBatchSummary] = useState<string | null>(null);
  const [createFindingOpen, setCreateFindingOpen] = useState(false);
  const [createFindingFormKey, setCreateFindingFormKey] = useState(0);
  const [createFindingInitialAnchor, setCreateFindingInitialAnchor] =
    useState<ReturnType<typeof extractSelectionAnchor>>(null);
  const [attachedSelection, setAttachedSelection] = useState<WriterAttachedSelection | null>(null);
  const [workspaceSideTab, setWorkspaceSideTab] = useState<"findings" | "writer">("findings");
  const [chatOutboundRequest, setChatOutboundRequest] = useState<ChatOutboundRequest | null>(null);
  const [chatGenerating, setChatGenerating] = useState(false);
  const outboundSeqRef = useRef(0);

  const clearAttachedSelection = useCallback(() => {
    setAttachedSelection(null);
  }, []);

  const consumeChatOutboundRequest = useCallback(() => {
    setChatOutboundRequest(null);
  }, []);

  useEffect(() => {
    if (!editor) {
      return;
    }
    const onSelectionUpdate = () => {
      const next = extractWriterAttachedSelection(editor);
      if (next) {
        setAttachedSelection(next);
      }
    };
    editor.on("selectionUpdate", onSelectionUpdate);
    return () => {
      editor.off("selectionUpdate", onSelectionUpdate);
    };
  }, [editor]);

  const showWriterWorkspace =
    article.source === "writer" && articleMode === "work";

  const openCreateFindingModal = useCallback(() => {
    setCreateFindingInitialAnchor(editor ? extractSelectionAnchor(editor) : null);
    setCreateFindingFormKey((key) => key + 1);
    setCreateFindingOpen(true);
  }, [editor]);
  const narrow = useMediaQuery(FINDINGS_MARGIN_NARROW_MEDIA);
  const soloMode = isSoloMode(meQuery.data, article.office.id);
  const translationArticle = !soloMode && isTranslationArticle(article);
  const passportQuery = useQuery({
    queryKey: queryKeys.passport(articleId),
    queryFn: () => getPassport(articleId),
    refetchInterval: (query) =>
      passportHasActiveRuns(query.state.data) ? 3000 : false,
  });
  const translationLayoutNarrow = useMediaQuery("(max-width: 75em)");
  const [originalColumnPreference, setOriginalColumnPreference] = useState<boolean | null>(null);
  const originalColumnVisible = translationArticle
    ? (originalColumnPreference ?? !translationLayoutNarrow)
    : false;

  const canRemember = useMemo(
    () => canRememberForArticle(meQuery.data, article),
    [meQuery.data, article],
  );

  const rememberAppliesToArticleOnly = useMemo(
    () => canRemember && !canRememberInOffice(meQuery.data, article.office.id),
    [canRemember, meQuery.data, article.office.id],
  );

  const allFindings = useMemo(
    () => findingsQuery.data ?? EMPTY_FINDINGS,
    [findingsQuery.data],
  );

  const visibleFindings = useMemo(() => {
    let list = filterPrototypeFindings(allFindings, showAllStatuses);
    if (typeFilter) list = list.filter((finding) => finding.type === typeFilter);
    if (severityFilter) list = list.filter((finding) => finding.severity === severityFilter);
    return list;
  }, [allFindings, showAllStatuses, typeFilter, severityFilter]);

  const autoFixPlan = useMemo(
    () => planBatchAutoFixes(visibleFindings, tracked),
    [visibleFindings, tracked],
  );

  const showAutoFixBatchButton =
    article.canEdit &&
    articleMode === "work" &&
    editor != null &&
    autoFixPlan.applicable.length > 0;

  const batchAutoFixMutation = useMutation({
    mutationFn: async () => {
      if (!editor) throw new Error("Редактор недоступен");
      const findingIds = applyBatchAutoFixes(editor, autoFixPlan.applicable);
      if (findingIds.length === 0) throw new Error("Не удалось применить автоправки");
      return decideFindingsBatch({
        findingIds,
        decision: { decision: "accept", remember: false },
      });
    },
    onSuccess: async () => {
      const applied = autoFixPlan.applicable.length;
      const parts = [`Применено автоправок: ${applied}`];
      if (autoFixPlan.skippedRelocated > 0) {
        parts.push(`Пропущено (перепривязанные): ${autoFixPlan.skippedRelocated}`);
      }
      if (autoFixPlan.skippedOverlap > 0) {
        parts.push(`пересечения: ${autoFixPlan.skippedOverlap}`);
      }
      setAutoFixBatchSummary(parts.join(". "));
      await queryClient.invalidateQueries({ queryKey: queryKeys.findingsAll(articleId) });
      await queryClient.invalidateQueries({ queryKey: queryKeys.passport(articleId) });
    },
  });

  const effectiveBatchIds = useMemo(() => {
    const openIds = new Set(
      visibleFindings.filter(isFindingOpenForDecision).map((finding) => finding.id),
    );
    return [...batchSelected].filter((id) => openIds.has(id));
  }, [batchSelected, visibleFindings]);

  const toggleBatchSelection = useCallback((findingId: string, checked: boolean) => {
    setBatchSelected((previous) => {
      const next = new Set(previous);
      if (checked) next.add(findingId);
      else next.delete(findingId);
      return next;
    });
  }, []);

  const clearBatchSelection = useCallback(() => {
    setBatchSelected(new Set());
  }, []);

  const showFixFindingsButton =
    showWriterWorkspace && article.canEdit && effectiveBatchIds.length > 0;

  const queueFixFindingsChat = useCallback(() => {
    outboundSeqRef.current += 1;
    const findingRefs = [...effectiveBatchIds];
    setWorkspaceSideTab("writer");
    setChatOutboundRequest({
      key: outboundSeqRef.current,
      body: { text: "Исправь эти находки", findingRefs },
      onSuccess: clearBatchSelection,
    });
  }, [clearBatchSelection, effectiveBatchIds]);

  const openCount = useMemo(
    () => allFindings.filter((finding) => finding.status === "open" || finding.status === "inProgress").length,
    [allFindings],
  );

  const editorFindings = articleMode === "read" ? EMPTY_FINDINGS : visibleFindings;

  const alignableFindings = useMemo(() => {
    if (articleMode !== "work") return [];
    const { anchored } = groupMarginFindings(visibleFindings);
    return partitionAnchoredMarginFindings(anchored, tracked).alignable;
  }, [articleMode, visibleFindings, tracked]);

  const { cardHeights, observeCard } = useCardHeightMap();
  const { cardTops, laneMinHeight } = useFindingMarginLayout({
    editor,
    alignableFindings,
    tracked,
    narrow: narrow === true,
    layoutRoot,
    laneRoot,
    cardHeights,
  });

  const handlePresentationChange = useCallback(
    (snapshot: {
      livePresentation: ReadonlyMap<string, FindingLivePresentation>;
      tracked: TrackedAnchor[];
      selectedFindingId: string | null;
    }) => {
      setLivePresentation(snapshot.livePresentation);
      setTracked(snapshot.tracked);
      setSelectedFindingId(snapshot.selectedFindingId);
    },
    [],
  );

  const handleCardActivate = useCallback(
    (findingId: string) => {
      if (!editor) return;
      const finding = visibleFindings.find((entry) => entry.id === findingId);
      if (!finding || !isFindingNavigable(finding, tracked)) return;
      activateFindingInEditor(editor, findingId, tracked);
    },
    [editor, visibleFindings, tracked],
  );

  useLayoutEffect(() => {
    if (articleMode !== "work" || !selectedFindingId) return;
    const card = document.querySelector<HTMLElement>(
      `[data-testid="finding-card-${selectedFindingId.slice(-3)}"]`,
    );
    card?.scrollIntoView?.({ block: "nearest" });
  }, [articleMode, selectedFindingId]);

  const setLayoutRef = useCallback((node: HTMLDivElement | null) => {
    setLayoutRoot(node);
  }, []);

  const setLaneRef = useCallback((node: HTMLDivElement | null) => {
    setLaneRoot(node);
  }, []);

  const layoutMode = narrow ? "flow" : "aligned";
  const showMargin = articleMode === "work";
  const listProps = {
    findings: visibleFindings,
    livePresentation,
    tracked,
    selectedFindingId,
    onCardActivate: handleCardActivate,
    mode: layoutMode as "flow" | "aligned",
    renderCardFooter: (finding: Finding) => (
      <Stack gap="xs">
        {!soloMode && finding.glossaryEntryId && isFindingOpenForDecision(finding) ? (
          <GlossaryFindingFooter
            articleId={articleId}
            officeId={article.office.id}
            finding={finding}
            editor={editor}
            tracked={tracked}
            findings={allFindings}
            canEdit={article.canEdit}
          />
        ) : null}
        {article.canEdit && editor != null ? (
          <FindingAutoFixControl
            articleId={articleId}
            finding={finding}
            editor={editor}
            tracked={tracked}
            editable={article.canEdit}
          />
        ) : null}
        <FindingDecisionControls
          articleId={articleId}
          finding={finding}
          canRemember={canRemember}
          rememberAppliesToArticleOnly={rememberAppliesToArticleOnly}
        />
        <FindingDiscussionThread findingId={finding.id} />
      </Stack>
    ),
    renderCardLeading: (finding: Finding) =>
      isFindingOpenForDecision(finding) ? (
        <Checkbox
          aria-label="Выбрать для пакетного решения"
          checked={batchSelected.has(finding.id)}
          onChange={(event) => toggleBatchSelection(finding.id, event.currentTarget.checked)}
        />
      ) : null,
    ...(layoutMode === "aligned"
      ? {
          cardTops,
          laneMinHeight,
          laneRef: setLaneRef,
          onCardElement: observeCard,
        }
      : {}),
  };

  const batchBar =
    effectiveBatchIds.length > 0 ? (
      <Stack gap="xs">
        <FindingsBatchBar
          articleId={articleId}
          selectedIds={effectiveBatchIds}
          canRemember={canRemember}
          onClearSelection={clearBatchSelection}
        />
        {showFixFindingsButton ? (
          <Button
            size="sm"
            variant="light"
            data-testid="writer-fix-findings"
            disabled={chatGenerating}
            onClick={queueFixFindingsChat}
          >
            Исправить эти находки
          </Button>
        ) : null}
      </Stack>
    ) : null;

  const writerWorkspacePanel = showWriterWorkspace ? (
    <WriterWorkspacePanel
      articleId={articleId}
      article={article}
      editor={editor}
      attachedSelection={attachedSelection}
      onClearAttachedSelection={clearAttachedSelection}
      outboundRequest={chatOutboundRequest}
      onOutboundRequestConsumed={consumeChatOutboundRequest}
      onGeneratingChange={setChatGenerating}
    />
  ) : null;

  const checksRunningHint =
    visibleFindings.length === 0 && passportHasActiveRuns(passportQuery.data) ? (
      <Text size="sm" c="dimmed" data-testid="demo-checks-running">
        Проверки выполняются…
      </Text>
    ) : null;

  const findingsSidePanel = (
    <Stack gap="sm">
      {batchBar}
      {checksRunningHint}
      <FindingMarginList {...listProps} />
    </Stack>
  );

  const marginTabs =
    showWriterWorkspace && writerWorkspacePanel ? (
      <Tabs
        value={workspaceSideTab}
        onChange={(value) => setWorkspaceSideTab((value ?? "findings") as "findings" | "writer")}
        keepMounted
      >
        <Tabs.List>
          <Tabs.Tab value="findings">Замечания</Tabs.Tab>
          <Tabs.Tab value="writer" data-testid="writer-workspace-tab">
            Писатель
          </Tabs.Tab>
        </Tabs.List>
        <Tabs.Panel value="findings" pt="sm">
          {findingsSidePanel}
        </Tabs.Panel>
        <Tabs.Panel value="writer" pt="sm">
          {writerWorkspacePanel}
        </Tabs.Panel>
      </Tabs>
    ) : (
      findingsSidePanel
    );

  const translationActionPanel = translationArticle ? (
      <Stack gap={4} align="flex-end">
        <ReleaseGateLink articleId={articleId} />
        <ActionPanelHeader
          articleId={articleId}
          flush={article.canEdit ? autosave.flush : undefined}
          soloMode={soloMode}
        />
      </Stack>
    ) : null;

  const originalColumnShowButton =
    translationArticle && !originalColumnVisible ? (
      <Button
        size="sm"
        variant="light"
        data-testid="translation-original-toggle"
        onClick={() => setOriginalColumnPreference(true)}
      >
        Показать оригинал
      </Button>
    ) : null;

  const originalColumnElement =
    translationArticle && originalColumnVisible && article.translationMode ? (
      <TranslationOriginalColumn
        articleId={articleId}
        translationMode={article.translationMode}
        onHide={() => setOriginalColumnPreference(false)}
      />
    ) : null;

  const workspaceMaxWidth = translationArticle
    ? articleMode === "work"
      ? 1680
      : 960
    : articleMode === "work"
      ? 1320
      : 960;

  const editorBlock = (
    <ArticleEditor
      key={autosave.editorSession}
      articleId={articleId}
      doc={autosave.editorDraft.doc}
      editable={article.canEdit}
      findings={editorFindings}
      onChange={autosave.onChange}
      onMappingError={autosave.onMappingError}
      onPresentationChange={handlePresentationChange}
      onEditorReady={setEditor}
    />
  );

  return (
    <Stack gap="md" maw={workspaceMaxWidth}>
      <Group justify="space-between" align="flex-start" wrap="wrap">
        <div>
          <Title order={2}>{article.title}</Title>
          <Text c="dimmed">{article.office.name}</Text>
        </div>
        <Group gap="md" align="flex-start" wrap="wrap">
          {!translationArticle ? (
            <ActionPanelHeader
              articleId={articleId}
              flush={article.canEdit ? autosave.flush : undefined}
              soloMode={soloMode}
            />
          ) : null}
          {article.canEdit && <CommitVersionButton articleId={articleId} flush={autosave.flush} />}
        </Group>
      </Group>
      {warnings.length > 0 && (
        <Alert color="yellow" title="Предупреждения импорта">
          <Stack gap={4}>
            {warnings.map((warning, index) => (
              <Text key={`${index}-${warning}`} size="sm">
                {warning}
              </Text>
            ))}
          </Stack>
        </Alert>
      )}
      <Tabs defaultValue="text" keepMounted>
        <Tabs.List>
          <Tabs.Tab value="text">Текст</Tabs.Tab>
          <Tabs.Tab value="versions">Версии</Tabs.Tab>
          <Tabs.Tab value="checks">Проверки</Tabs.Tab>
        </Tabs.List>
        <Tabs.Panel value="text" pt="md">
          <Stack gap="md">
            <Group justify="space-between" align="flex-end" wrap="wrap">
              <SegmentedControl
                value={articleMode}
                onChange={(value) => setArticleMode(value as "work" | "read")}
                data={[
                  { label: "Работа", value: "work" },
                  { label: "Чтение", value: "read" },
                ]}
              />
              <DraftSaveStatus
                state={autosave.state}
                onRetry={autosave.retry}
                onReload={autosave.reloadServer}
                onOverwrite={autosave.overwriteLocal}
              />
            </Group>
            {findingsQuery.isError && (
              <Alert color="red" title="Не удалось загрузить замечания">
                <Text size="sm">Редактор доступен; список замечаний временно недоступен.</Text>
              </Alert>
            )}
            {autoFixBatchSummary ? (
              <Alert color="green" variant="light">
                {autoFixBatchSummary}
              </Alert>
            ) : null}
            {showMargin && !narrow && (
              <Group justify="space-between" align="flex-end" wrap="wrap">
                <FindingsFilterBar
                  openCount={openCount}
                  showAllStatuses={showAllStatuses}
                  onShowAllStatusesChange={setShowAllStatuses}
                  typeFilter={typeFilter}
                  onTypeFilterChange={setTypeFilter}
                  severityFilter={severityFilter}
                  onSeverityFilterChange={setSeverityFilter}
                />
                <Group gap="xs">
                  <Button
                    size="sm"
                    variant="light"
                    data-testid="create-finding-open"
                    onClick={openCreateFindingModal}
                  >
                    Добавить замечание
                  </Button>
                  {showAutoFixBatchButton ? (
                    <Button
                      size="sm"
                      variant="light"
                      data-testid="findings-autofix-batch"
                      disabled={batchAutoFixMutation.isPending}
                      loading={batchAutoFixMutation.isPending}
                      onClick={() => {
                        setAutoFixBatchSummary(null);
                        batchAutoFixMutation.mutate();
                      }}
                    >
                      Применить все автоправки ({autoFixPlan.applicable.length})
                    </Button>
                  ) : null}
                </Group>
              </Group>
            )}
            {showMargin ? (
              <Box ref={setLayoutRef} data-testid="findings-layout" data-layout-mode={layoutMode}>
                {narrow ? (
                  <Stack gap="md">
                    {translationArticle ? originalColumnShowButton : null}
                    {translationArticle ? originalColumnElement : null}
                    {showMargin && (
                      <Group justify="space-between" align="flex-end" wrap="wrap">
                        <FindingsFilterBar
                          openCount={openCount}
                          showAllStatuses={showAllStatuses}
                          onShowAllStatusesChange={setShowAllStatuses}
                          typeFilter={typeFilter}
                          onTypeFilterChange={setTypeFilter}
                          severityFilter={severityFilter}
                          onSeverityFilterChange={setSeverityFilter}
                        />
                        <Group gap="xs">
                          <Button
                            size="sm"
                            variant="light"
                            data-testid="create-finding-open"
                            onClick={openCreateFindingModal}
                          >
                            Добавить замечание
                          </Button>
                          {showAutoFixBatchButton ? (
                            <Button
                              size="sm"
                              variant="light"
                              data-testid="findings-autofix-batch"
                              disabled={batchAutoFixMutation.isPending}
                              loading={batchAutoFixMutation.isPending}
                              onClick={() => {
                                setAutoFixBatchSummary(null);
                                batchAutoFixMutation.mutate();
                              }}
                            >
                              Применить все автоправки ({autoFixPlan.applicable.length})
                            </Button>
                          ) : null}
                        </Group>
                      </Group>
                    )}
                    {editorBlock}
                    {marginTabs}
                    {translationActionPanel}
                  </Stack>
                ) : translationArticle ? (
                  <Stack gap="sm">
                    {originalColumnShowButton}
                    {translationLayoutNarrow ? originalColumnElement : null}
                    <Group align="flex-start" wrap="nowrap" gap="md">
                      {translationLayoutNarrow ? null : originalColumnElement}
                      <Box flex={1} miw={0}>
                        {editorBlock}
                      </Box>
                      <Box flex={1} miw={0}>
                        <Stack gap="sm" data-testid="translation-review-rail">
                          {marginTabs}
                          {translationActionPanel}
                        </Stack>
                      </Box>
                    </Group>
                  </Stack>
                ) : (
                  <Group align="flex-start" wrap="nowrap" gap="md">
                    <Box flex={1} miw={0}>
                      {editorBlock}
                    </Box>
                    <Box flex={1} miw={0}>
                      {marginTabs}
                    </Box>
                  </Group>
                )}
              </Box>
            ) : translationArticle ? (
              <Stack gap="md">
                {originalColumnShowButton}
                {narrow || translationLayoutNarrow ? (
                  <Stack gap="md">
                    {originalColumnElement}
                    {editorBlock}
                  </Stack>
                ) : (
                  <Group align="flex-start" wrap="nowrap" gap="md">
                    {originalColumnElement}
                    <Box flex={1} miw={0}>
                      {editorBlock}
                    </Box>
                  </Group>
                )}
              </Stack>
            ) : (
              editorBlock
            )}
          </Stack>
        </Tabs.Panel>
        <Tabs.Panel value="versions" pt="md">
          <VersionsPanel articleId={articleId} />
        </Tabs.Panel>
        <Tabs.Panel value="checks" pt="md">
          <ChecksPassportPanel articleId={articleId} />
        </Tabs.Panel>
      </Tabs>
      <CreateFindingModal
        articleId={articleId}
        opened={createFindingOpen}
        onClose={() => setCreateFindingOpen(false)}
        initialAnchor={createFindingInitialAnchor}
        formKey={createFindingFormKey}
      />
    </Stack>
  );
}

export function ArticlePage() {
  const { id = "" } = useParams<{ id: string }>();
  const location = useLocation();
  const state = location.state as ArticleLocationState | null;
  const warnings = state?.importWarnings?.filter((warning) => warning.trim().length > 0) ?? [];

  const articleQuery = useQuery({
    queryKey: ["article", id],
    queryFn: async () =>
      unwrap(
        await apiClient.GET("/articles/{id}", {
          params: { path: { id } },
        }),
      ),
  });
  const draftQuery = useQuery({
    queryKey: ["draft", id],
    queryFn: () => getDraft(id),
  });

  const error = articleQuery.error ?? draftQuery.error;
  if (error) {
    return (
      <Alert color="red" title="Не удалось загрузить материал" maw={760}>
        <Stack gap="sm" align="flex-start">
          <Text size="sm">{error instanceof ApiError ? error.message : "Попробуйте ещё раз."}</Text>
          <Button
            onClick={() => {
              void articleQuery.refetch();
              void draftQuery.refetch();
            }}
          >
            Повторить
          </Button>
        </Stack>
      </Alert>
    );
  }

  if (articleQuery.isPending || draftQuery.isPending || !articleQuery.data || !draftQuery.data) {
    return (
      <Center mih={200}>
        <Loader aria-label="Загрузка материала" />
      </Center>
    );
  }

  const article = articleQuery.data;

  if (article.state === "assignment") {
    return (
      <AssignmentArticleShell
        key={id}
        articleId={id}
        article={article}
        warnings={warnings}
      />
    );
  }

  return (
    <ArticleWorkspace
      key={id}
      articleId={id}
      article={article}
      initialDraft={draftQuery.data}
      warnings={warnings}
    />
  );
}