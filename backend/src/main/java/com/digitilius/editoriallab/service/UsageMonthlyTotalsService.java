// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service;

import com.digitilius.editoriallab.entity.UsageRecord;
import io.jmix.core.DataManager;
import io.jmix.core.FetchPlan;
import io.jmix.core.Metadata;
import io.jmix.core.entity.KeyValueEntity;
import io.jmix.core.querycondition.Condition;
import org.springframework.lang.Nullable;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class UsageMonthlyTotalsService {

    /**
     * Calendar months for monthly totals use Europe/Moscow.
     */
    public static final ZoneId USAGE_REPORT_ZONE = ZoneId.of("Europe/Moscow");

    public static final int MAX_RECORDS_FOR_MONTHLY_TOTALS = 100_000;

    private static final int LOAD_LIMIT = MAX_RECORDS_FOR_MONTHLY_TOTALS + 1;

    private final DataManager dataManager;
    private final Metadata metadata;

    public UsageMonthlyTotalsService(DataManager dataManager, Metadata metadata) {
        this.dataManager = dataManager;
        this.metadata = metadata;
    }

    public record MonthlyTotalsResult(List<KeyValueEntity> rows, boolean truncated) {}

    /**
     * Sum of {@code costRub} for the given office in the current calendar month ({@link #USAGE_REPORT_ZONE}),
     * excluding BYOK usage ({@code ownKey == true}).
     */
    public BigDecimal spendRubCurrentMonthExcludingOwnKey(UUID officeId) {
        YearMonth month = YearMonth.now(USAGE_REPORT_ZONE);
        OffsetDateTime from = month.atDay(1).atStartOfDay(USAGE_REPORT_ZONE).toOffsetDateTime();
        OffsetDateTime to = month.plusMonths(1).atDay(1).atStartOfDay(USAGE_REPORT_ZONE).toOffsetDateTime();
        BigDecimal sum = dataManager.unconstrained()
                .loadValue("select sum(r.costRub) from editlab_UsageRecord r "
                                + "where r.office.id = :officeId "
                                + "and r.at >= :from and r.at < :to "
                                + "and (r.ownKey is null or r.ownKey = false)",
                        BigDecimal.class)
                .parameter("officeId", officeId)
                .parameter("from", from)
                .parameter("to", to)
                .optional()
                .orElse(null);
        return sum == null ? BigDecimal.ZERO : sum;
    }

    public MonthlyTotalsResult computeMonthlyTotals(@Nullable Condition condition) {
        var queryLoader = dataManager.load(UsageRecord.class)
                .query("select r from editlab_UsageRecord r order by r.at desc");
        java.util.function.Consumer<io.jmix.core.FetchPlanBuilder> fetchPlan = fp -> fp
                .addFetchPlan(FetchPlan.BASE)
                .add("office", FetchPlan.INSTANCE_NAME);
        List<UsageRecord> loaded = condition != null
                ? queryLoader.condition(condition).maxResults(LOAD_LIMIT).fetchPlan(fetchPlan).list()
                : queryLoader.maxResults(LOAD_LIMIT).fetchPlan(fetchPlan).list();
        boolean truncated = loaded.size() > MAX_RECORDS_FOR_MONTHLY_TOTALS;
        if (truncated) {
            loaded = new ArrayList<>(loaded.subList(0, MAX_RECORDS_FOR_MONTHLY_TOTALS));
        }
        return new MonthlyTotalsResult(buildRows(loaded), truncated);
    }

    private List<KeyValueEntity> buildRows(List<UsageRecord> records) {
        Map<AggregateKey, MutableTotals> buckets = new HashMap<>();
        for (UsageRecord record : records) {
            if (record.getAt() == null || record.getOffice() == null) {
                continue;
            }
            YearMonth month = YearMonth.from(record.getAt().atZoneSameInstant(USAGE_REPORT_ZONE));
            String officeName = record.getOffice().getName();
            AggregateKey key = new AggregateKey(record.getOffice().getId(), officeName, month);
            MutableTotals totals = buckets.computeIfAbsent(key, ignored -> new MutableTotals(officeName, month));
            totals.recordCount++;
            totals.inputTokens += nullToZero(record.getInputTokens());
            totals.outputTokens += nullToZero(record.getOutputTokens());
            totals.searchCalls += nullToZero(record.getSearchCalls());
            if (record.getCostRub() != null) {
                totals.costRub = totals.costRub.add(record.getCostRub());
            }
            if (Boolean.TRUE.equals(record.getOwnKey()) && record.getCostRub() != null) {
                totals.costRubOwnKey = totals.costRubOwnKey.add(record.getCostRub());
            }
        }
        List<KeyValueEntity> rows = new ArrayList<>(buckets.size());
        for (Map.Entry<AggregateKey, MutableTotals> entry : buckets.entrySet()) {
            MutableTotals totals = entry.getValue();
            KeyValueEntity row = metadata.create(KeyValueEntity.class);
            row.setValue("officeName", totals.officeName);
            row.setValue("month", totals.month.toString());
            row.setValue("recordCount", totals.recordCount);
            row.setValue("inputTokens", totals.inputTokens);
            row.setValue("outputTokens", totals.outputTokens);
            row.setValue("searchCalls", totals.searchCalls);
            row.setValue("costRub", totals.costRub);
            row.setValue("costRubOwnKey", totals.costRubOwnKey);
            rows.add(row);
        }
        rows.sort(Comparator
                .comparing((KeyValueEntity row) -> (String) row.getValue("officeName"))
                .thenComparing(row -> (String) row.getValue("month"), Comparator.reverseOrder()));
        return rows;
    }

    private static long nullToZero(Integer value) {
        return value == null ? 0L : value.longValue();
    }

    private record AggregateKey(UUID officeId, String officeName, YearMonth month) {}

    private static final class MutableTotals {
        private final String officeName;
        private final YearMonth month;
        private long recordCount;
        private long inputTokens;
        private long outputTokens;
        private long searchCalls;
        private BigDecimal costRub = BigDecimal.ZERO;
        private BigDecimal costRubOwnKey = BigDecimal.ZERO;

        private MutableTotals(String officeName, YearMonth month) {
            this.officeName = officeName;
            this.month = month;
        }
    }
}
