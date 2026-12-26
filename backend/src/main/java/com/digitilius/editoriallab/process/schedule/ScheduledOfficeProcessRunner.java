// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.schedule;

import com.digitilius.editoriallab.entity.EditorialOfficeStatus;
import com.digitilius.editoriallab.entity.OfficeProcess;
import com.digitilius.editoriallab.entity.OfficeProcessTrigger;
import com.digitilius.editoriallab.entity.WorkSubjectType;
import com.digitilius.editoriallab.process.DigestLaunchOutcome;
import com.digitilius.editoriallab.process.DigestProcessStarter;
import com.digitilius.editoriallab.process.EngineProperties;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.security.SystemAuthenticator;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Evaluates SCHEDULED digest office processes and starts a digest for the latest due cron slot.
 */
@Service
public class ScheduledOfficeProcessRunner {

    private static final Logger log = LoggerFactory.getLogger(ScheduledOfficeProcessRunner.class);

    private final DataManager dataManager;
    private final SystemAuthenticator systemAuthenticator;
    private final EngineProperties engineProperties;
    private final OfficeProcessScheduleRepository scheduleRepository;
    private final DigestProcessStarter digestProcessStarter;
    private final ScheduledProcessClock clock;
    private final AtomicBoolean engineDisabledLogged = new AtomicBoolean();

    public ScheduledOfficeProcessRunner(DataManager dataManager,
                                        SystemAuthenticator systemAuthenticator,
                                        EngineProperties engineProperties,
                                        OfficeProcessScheduleRepository scheduleRepository,
                                        DigestProcessStarter digestProcessStarter,
                                        ObjectProvider<ScheduledProcessClock> clockProvider) {
        this.dataManager = dataManager;
        this.systemAuthenticator = systemAuthenticator;
        this.engineProperties = engineProperties;
        this.scheduleRepository = scheduleRepository;
        this.digestProcessStarter = digestProcessStarter;
        this.clock = clockProvider.getIfAvailable(() -> Clock.systemUTC()::instant);
    }

    public void runOnce() {
        systemAuthenticator.withSystem(() -> {
            if (!engineProperties.isEnabled()) {
                if (engineDisabledLogged.compareAndSet(false, true)) {
                    log.debug("Scheduled office-process tick skipped: engine integration disabled");
                }
                return null;
            }
            engineDisabledLogged.set(false);
            Instant now = clock.instant();
            List<OfficeProcess> rows = loadScheduledDigestProcesses();
            for (OfficeProcess row : rows) {
                try {
                    processRow(row, now);
                } catch (RuntimeException e) {
                    log.warn("Scheduled tick failed for office process {}: {}", row.getId(), e.getMessage(), e);
                }
            }
            return null;
        });
    }

    private List<OfficeProcess> loadScheduledDigestProcesses() {
        return dataManager.load(OfficeProcess.class)
                .query("select op from editlab_OfficeProcess op "
                        + "where op.triggerType = :scheduled "
                        + "and op.subjectType = :digest "
                        + "and (op.active is null or op.active = true) "
                        + "and op.office.status = :activeOffice "
                        + "and op.cron is not null and op.cron <> ''")
                .parameter("scheduled", OfficeProcessTrigger.SCHEDULED.getId())
                .parameter("digest", WorkSubjectType.DIGEST.getId())
                .parameter("activeOffice", EditorialOfficeStatus.ACTIVE.getId())
                .fetchPlan(builder -> builder.addFetchPlan(FetchPlan.BASE).add("office", FetchPlan.BASE))
                .list();
    }

    private void processRow(OfficeProcess row, Instant now) {
        String cronRaw = row.getCron();
        if (cronRaw == null || cronRaw.isBlank()) {
            return;
        }
        ZoneId zone;
        try {
            zone = CronScheduleSupport.resolveZone(row.getTimeZone());
            CronScheduleSupport.parseCron(cronRaw);
        } catch (RuntimeException e) {
            log.warn("Skipping office process {}: invalid schedule ({} {})", row.getId(), cronRaw, e.getMessage());
            return;
        }

        if (row.getLastTriggeredAt() == null) {
            if (scheduleRepository.initializeLastTriggeredAtIfNull(row.getId(), now)) {
                log.info("Initialized lastTriggeredAt for office process {}", row.getId());
            }
            return;
        }

        var expression = CronScheduleSupport.parseCron(cronRaw);
        Optional<Instant> slotOpt = CronScheduleSupport.latestSlotAtOrBefore(expression, zone, now);
        if (slotOpt.isEmpty()) {
            return;
        }
        Instant slot = slotOpt.get();
        OffsetDateTime previous = row.getLastTriggeredAt();
        if (!slot.isAfter(previous.toInstant())) {
            return;
        }

        OffsetDateTime slotOffset = OfficeProcessScheduleRepository.toOffset(slot);
        if (!scheduleRepository.claimSlot(row.getId(), row.getVersion(), previous, slotOffset)) {
            return;
        }

        DigestLaunchOutcome outcome = digestProcessStarter.startScheduled(row.getId(), slot);
        switch (outcome) {
            case DigestLaunchOutcome.Started started ->
                    log.info("Started scheduled digest {} (process {}) for office process {}",
                            started.digestId(), started.processInstanceId(), row.getId());
            case DigestLaunchOutcome.SkippedActiveDigest skipped ->
                    log.info("Skipping scheduled digest for office process {}: active digest {} in COLLECTING/SELECTION",
                            row.getId(), skipped.existingDigestId());
            case DigestLaunchOutcome.SkippedDuplicateSlot() ->
                    log.info("Scheduled slot {} for office process {} already has a digest", slot, row.getId());
            case DigestLaunchOutcome.SkippedEngineDisabled() ->
                    scheduleRepository.restoreLastTriggeredAt(row.getId(), slotOffset, previous);
            case DigestLaunchOutcome.FailedEngine() -> {
                log.warn("Restoring lastTriggeredAt for office process {} after engine failure", row.getId());
                scheduleRepository.restoreLastTriggeredAt(row.getId(), slotOffset, previous);
            }
        }
    }
}