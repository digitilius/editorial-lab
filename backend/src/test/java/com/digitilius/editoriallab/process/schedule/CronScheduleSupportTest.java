// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.schedule;

import org.junit.jupiter.api.Test;
import org.springframework.scheduling.support.CronExpression;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CronScheduleSupportTest {

  private static final ZoneId MOSCOW = ZoneId.of("Europe/Moscow");

  @Test
  void normalizesFiveFieldCron() {
    assertThat(CronScheduleSupport.normalizeCronExpression("0 10 * * 3")).isEqualTo("0 0 10 * * 3");
  }

  @Test
  void keepsSixFieldCron() {
    assertThat(CronScheduleSupport.normalizeCronExpression("0 0 10 * * 3")).isEqualTo("0 0 10 * * 3");
  }

  @Test
  void rejectsInvalidFieldCount() {
    assertThatThrownBy(() -> CronScheduleSupport.normalizeCronExpression("0 10 *"))
        .isInstanceOf(CronScheduleSupport.InvalidCronException.class);
  }

  @Test
  void rejectsInvalidCron() {
    assertThatThrownBy(() -> CronScheduleSupport.parseCron("not a cron"))
        .isInstanceOf(CronScheduleSupport.InvalidCronException.class);
  }

  @Test
  void weeklyWednesdayTenMoscow() {
    CronExpression expr = CronScheduleSupport.parseCron("0 10 * * 3");
    Instant now = ZonedDateTime.of(2024, 1, 10, 10, 30, 0, 0, MOSCOW).toInstant();
    Optional<Instant> slot = CronScheduleSupport.latestSlotAtOrBefore(expr, MOSCOW, now);
    assertThat(slot).isPresent();
    ZonedDateTime slotLocal = slot.get().atZone(MOSCOW);
    assertThat(slotLocal.getYear()).isEqualTo(2024);
    assertThat(slotLocal.getMonthValue()).isEqualTo(1);
    assertThat(slotLocal.getDayOfMonth()).isEqualTo(10);
    assertThat(slotLocal.getHour()).isEqualTo(10);
    assertThat(slotLocal.getMinute()).isZero();
  }

  @Test
  void includesExactFireTime() {
    CronExpression expr = CronScheduleSupport.parseCron("0 10 * * 3");
    Instant now = ZonedDateTime.of(2024, 1, 10, 10, 0, 0, 0, MOSCOW).toInstant();
    Optional<Instant> slot = CronScheduleSupport.latestSlotAtOrBefore(expr, MOSCOW, now);
    assertThat(slot).contains(now);
  }

  @Test
  void sixFieldWeeklyWednesday() {
    CronExpression expr = CronScheduleSupport.parseCron("0 0 10 * * 3");
    Instant now = ZonedDateTime.of(2024, 1, 10, 11, 0, 0, 0, MOSCOW).toInstant();
    Optional<Instant> slot = CronScheduleSupport.latestSlotAtOrBefore(expr, MOSCOW, now);
    assertThat(slot).isPresent();
    assertThat(slot.get().atZone(MOSCOW).getHour()).isEqualTo(10);
  }

  @Test
  void invalidTimeZoneRejected() {
    assertThatThrownBy(() -> CronScheduleSupport.resolveZone("Not/AZone"))
        .isInstanceOf(CronScheduleSupport.InvalidTimeZoneException.class);
  }

  @Test
  void minutelyCronResolvesQuickly() {
    CronExpression expr = CronScheduleSupport.parseCron("0 * * * * *");
    Instant now = Instant.now(Clock.systemUTC());
    long start = System.nanoTime();
    Optional<Instant> slot = CronScheduleSupport.latestSlotAtOrBefore(expr, ZoneId.of("UTC"), now);
    long elapsedMs = (System.nanoTime() - start) / 1_000_000;
    assertThat(slot).isPresent();
    assertThat(elapsedMs).isLessThan(200);
  }
}