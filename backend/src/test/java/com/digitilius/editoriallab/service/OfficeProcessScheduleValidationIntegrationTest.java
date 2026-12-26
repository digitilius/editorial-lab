// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.EditorialOfficeStatus;
import com.digitilius.editoriallab.entity.OfficeProcess;
import com.digitilius.editoriallab.entity.OfficeProcessTrigger;
import com.digitilius.editoriallab.entity.WorkSubjectType;
import com.digitilius.editoriallab.process.DigestCycleProcess;
import com.digitilius.editoriallab.test_support.AuthenticatedAsAdmin;
import io.jmix.core.DataManager;
import io.jmix.core.validation.CustomValidationException;
import io.jmix.data.PersistenceHints;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ExtendWith(AuthenticatedAsAdmin.class)
@ActiveProfiles("test")
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class OfficeProcessScheduleValidationIntegrationTest {

  @Autowired DataManager dataManager;

  private final List<UUID> officesToRemove = new ArrayList<>();
  private final List<UUID> processesToRemove = new ArrayList<>();

  @AfterEach
  void cleanup() {
    var ctx = new io.jmix.core.SaveContext().setHint(PersistenceHints.SKIP_ENTITY_CHANGED_EVENT, true);
    for (UUID id : processesToRemove) {
      dataManager.load(OfficeProcess.class).id(id).optional().ifPresent(ctx::removing);
    }
    for (UUID id : officesToRemove) {
      dataManager.load(OfficeProcess.class)
          .query("select op from editlab_OfficeProcess op where op.office.id = :id")
          .parameter("id", id)
          .list()
          .forEach(ctx::removing);
      dataManager.load(EditorialOffice.class).id(id).optional().ifPresent(ctx::removing);
    }
    dataManager.save(ctx);
    processesToRemove.clear();
    officesToRemove.clear();
  }

  @Test
  void invalidCronRejected() {
    OfficeProcess row = scheduledRow();
    row.setCron("bad cron");
    assertThatThrownBy(() -> dataManager.save(row))
        .isInstanceOf(CustomValidationException.class)
        .hasMessageContaining("Некорректное cron-выражение");
  }

  @Test
  void invalidTimeZoneRejected() {
    OfficeProcess row = scheduledRow();
    row.setCron("0 10 * * *");
    row.setTimeZone("Nowhere/Zone");
    assertThatThrownBy(() -> dataManager.save(row))
        .isInstanceOf(CustomValidationException.class)
        .hasMessageContaining("Некорректный часовой пояс");
  }

  @Test
  void validFiveFieldCronAccepted() {
    OfficeProcess row = scheduledRow();
    row.setCron("0 10 * * *");
    row = dataManager.save(row);
    processesToRemove.add(row.getId());
    assertThat(row.getCron()).isEqualTo("0 10 * * *");
  }

  @Test
  void lastTriggeredAtResetWhenCronChanges() {
    OfficeProcess row = scheduledRow();
    row.setCron("0 10 * * *");
    row = dataManager.save(row);
    processesToRemove.add(row.getId());

    row.setLastTriggeredAt(OffsetDateTime.now());
    row = dataManager.save(row);
    assertThat(row.getLastTriggeredAt()).isNotNull();

    row.setCron("0 11 * * *");
    row = dataManager.save(row);
    assertThat(row.getLastTriggeredAt()).isNull();
  }

  private OfficeProcess scheduledRow() {
    EditorialOffice office = dataManager.create(EditorialOffice.class);
    office.setName("Schedule validation");
    office.setSlug("sched-val-" + System.nanoTime());
    office.setStatus(EditorialOfficeStatus.ACTIVE);
    office = dataManager.save(office);
    officesToRemove.add(office.getId());

    OfficeProcess row = dataManager.create(OfficeProcess.class);
    row.setOffice(office);
    row.setProcessKey(DigestCycleProcess.PROCESS_KEY);
    row.setSubjectType(WorkSubjectType.DIGEST);
    row.setTriggerType(OfficeProcessTrigger.SCHEDULED);
    row.setCron("0 0 * * *");
    row.setActive(true);
  return row;
  }
}