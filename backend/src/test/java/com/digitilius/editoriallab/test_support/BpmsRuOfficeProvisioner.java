// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.test_support;

import com.digitilius.editoriallab.entity.Dictionary;
import com.digitilius.editoriallab.entity.DictionaryKind;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.OfficeFeedSource;
import com.digitilius.editoriallab.entity.OfficeFeedSourceKind;
import com.digitilius.editoriallab.entity.OfficeProcess;
import com.digitilius.editoriallab.entity.OfficeProcessTrigger;
import com.digitilius.editoriallab.entity.OfficeSettings;
import com.digitilius.editoriallab.entity.Styleguide;
import com.digitilius.editoriallab.entity.WorkSubjectType;
import com.digitilius.editoriallab.process.DigestCycleProcess;
import com.digitilius.editoriallab.process.GlossaryTermApprovalProcess;
import com.digitilius.editoriallab.process.ProcessDeployer;
import com.digitilius.editoriallab.process.TranslationCycleProcess;
import com.digitilius.editoriallab.publication.PublicationTargetService;
import com.digitilius.editoriallab.service.AgentIdentityService;
import com.digitilius.editoriallab.service.DictionaryEntryImportService;
import com.digitilius.editoriallab.sources.url.UrlFetchTestSupport;
import io.jmix.core.DataManager;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.core.io.ClassPathResource;

/**
 * Test-only idempotent setup for a dedicated bpms.ru-style office (processes, dictionaries, feed, publish target).
 */
public final class BpmsRuOfficeProvisioner {

    public record Provisioned(
            UUID officeId,
            OfficeProcess digestProcess,
            Dictionary glossaryDictionary,
            OfficeFeedSource feedSource,
            String publicationTargetKey) {}

    private BpmsRuOfficeProvisioner() {}

    public static Provisioned provision(
            DataManager dataManager,
            DictionaryEntryImportService dictionaryImportService,
            PublicationTargetService publicationTargetService,
            AgentIdentityService agentIdentityService,
            ProcessDeployer processDeployer,
            EditorialOffice office,
            String feedUrl,
            String wordpressEndpoint,
            List<Object> toRemove)
            throws IOException {
        office.setName("BPMS.ru E2E");
        office.setSlug("bpms-ru-e2e-" + System.nanoTime());
        office = dataManager.save(office);

        OfficeProcess digest = saveProcess(
                dataManager, office, DigestCycleProcess.PROCESS_KEY, WorkSubjectType.DIGEST,
                OfficeProcessTrigger.SCHEDULED, "0 10 * * 3", "Europe/Moscow", true);
        OfficeProcess translation = saveProcess(
                dataManager, office, TranslationCycleProcess.PROCESS_KEY, WorkSubjectType.ARTICLE,
                OfficeProcessTrigger.MANUAL, null, null, true);
        OfficeProcess glossary = saveProcess(
                dataManager, office, GlossaryTermApprovalProcess.PROCESS_KEY, WorkSubjectType.GLOSSARY_ENTRY,
                OfficeProcessTrigger.MANUAL, null, null, true);
        toRemove.add(digest);
        toRemove.add(translation);
        toRemove.add(glossary);

        Dictionary glossaryDictionary = dataManager.create(Dictionary.class);
        glossaryDictionary.setOffice(office);
        glossaryDictionary.setKind(DictionaryKind.GLOSSARY);
        glossaryDictionary.setName("bpms.ru синтетический глоссарий");
        glossaryDictionary.setIsDefault(true);
        glossaryDictionary = dataManager.save(glossaryDictionary);
        toRemove.add(glossaryDictionary);

        try (InputStream glossaryCsv = new ClassPathResource("fixtures/bpms-glossary-sample.csv").getInputStream()) {
            dictionaryImportService.importRows(glossaryDictionary, glossaryCsv, "bpms-glossary-sample.csv");
        }

        Styleguide markdown = dataManager.create(Styleguide.class);
        markdown.setOffice(office);
        markdown.setName("bpms.ru: стандарты публикации (синтетика)");
        markdown.setActive(true);
        markdown.setContent("""
                ## Атрибуция и прозрачность
                - Указывать источник перевода и редактора.
                - Раскрывать использование ИИ при подготовке материала.
                ## Оригинальная дата
                - Для переводов фиксировать дату первой публикации оригинала, если известна.
                """);
        markdown = dataManager.save(markdown);
        toRemove.add(markdown);

        OfficeSettings settings = dataManager.create(OfficeSettings.class);
        settings.setOffice(office);
        settings.setEnabledChecks("typography,style,glossary,requirements");
        settings.setGlossary(glossaryDictionary);
        settings.setStyleguides(new ArrayList<>(List.of(markdown)));
        settings = dataManager.save(settings);
        toRemove.add(settings);

        OfficeFeedSource feed = dataManager.create(OfficeFeedSource.class);
        feed.setOffice(office);
        feed.setUrl(feedUrl);
        feed.setKind(OfficeFeedSourceKind.RSS);
        feed.setTitle("E2E RSS");
        feed.setActive(true);
        feed = dataManager.save(feed);
        toRemove.add(feed);

        publicationTargetService.create(
                office,
                "wordpress",
                "main",
                wordpressEndpoint,
                Map.of("username", "editor", "applicationPassword", "app-pass-synthetic"));

        agentIdentityService.ensureAgent(office.getId());
        processDeployer.ensureDeployed(office.getId());

        return new Provisioned(office.getId(), digest, glossaryDictionary, feed, "main");
    }

    public static String feedUrl(int port, String path) {
        return "http://" + UrlFetchTestSupport.TEST_HOST + ":" + port + path;
    }

    private static OfficeProcess saveProcess(
            DataManager dataManager,
            EditorialOffice office,
            String processKey,
            WorkSubjectType subjectType,
            OfficeProcessTrigger trigger,
            String cron,
            String timeZone,
            boolean active) {
        OfficeProcess row = dataManager.create(OfficeProcess.class);
        row.setOffice(office);
        row.setProcessKey(processKey);
        row.setSubjectType(subjectType);
        row.setTriggerType(trigger);
        row.setCron(cron);
        row.setTimeZone(timeZone);
        // A default office process must be MANUAL; the scheduled digest is started by the runner regardless.
        row.setIsDefault(trigger == OfficeProcessTrigger.MANUAL
                && subjectType != WorkSubjectType.GLOSSARY_ENTRY);
        row.setActive(active);
        return dataManager.save(row);
    }
}