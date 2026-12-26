// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.schedule;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

@Repository
public class OfficeProcessScheduleRepository {

    private final JdbcTemplate jdbcTemplate;

    public OfficeProcessScheduleRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean initializeLastTriggeredAtIfNull(UUID id, Instant now) {
        int updated = jdbcTemplate.update(
                """
                        UPDATE EDITLAB_OFFICE_PROCESS
                        SET LAST_TRIGGERED_AT = ?, VERSION = VERSION + 1
                        WHERE ID = ? AND LAST_TRIGGERED_AT IS NULL
                        """,
                Timestamp.from(now),
                id);
        return updated == 1;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean claimSlot(UUID id, int version, @Nullable OffsetDateTime previous, OffsetDateTime slot) {
        Timestamp prevTs = previous == null ? null : Timestamp.from(previous.toInstant());
        Timestamp slotTs = Timestamp.from(slot.toInstant());
        int updated;
        if (previous == null) {
            updated = jdbcTemplate.update(
                    """
                            UPDATE EDITLAB_OFFICE_PROCESS
                            SET LAST_TRIGGERED_AT = ?, VERSION = VERSION + 1
                            WHERE ID = ? AND VERSION = ? AND LAST_TRIGGERED_AT IS NULL
                            """,
                    slotTs,
                    id,
                    version);
        } else {
            updated = jdbcTemplate.update(
                    """
                            UPDATE EDITLAB_OFFICE_PROCESS
                            SET LAST_TRIGGERED_AT = ?, VERSION = VERSION + 1
                            WHERE ID = ? AND VERSION = ? AND LAST_TRIGGERED_AT = ?
                            """,
                    slotTs,
                    id,
                    version,
                    prevTs);
        }
        return updated == 1;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean restoreLastTriggeredAt(UUID id, OffsetDateTime claimedSlot, @Nullable OffsetDateTime previous) {
        Timestamp claimedTs = Timestamp.from(claimedSlot.toInstant());
        Timestamp prevTs = previous == null ? null : Timestamp.from(previous.toInstant());
        int updated;
        if (previous == null) {
            updated = jdbcTemplate.update(
                    """
                            UPDATE EDITLAB_OFFICE_PROCESS
                            SET LAST_TRIGGERED_AT = NULL, VERSION = VERSION + 1
                            WHERE ID = ? AND LAST_TRIGGERED_AT = ?
                            """,
                    id,
                    claimedTs);
        } else {
            updated = jdbcTemplate.update(
                    """
                            UPDATE EDITLAB_OFFICE_PROCESS
                            SET LAST_TRIGGERED_AT = ?, VERSION = VERSION + 1
                            WHERE ID = ? AND LAST_TRIGGERED_AT = ?
                            """,
                    prevTs,
                    id,
                    claimedTs);
        }
        return updated == 1;
    }

    public static OffsetDateTime toOffset(Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}