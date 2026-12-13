// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

/**
 * Names shared with the first-slice BPMN ({@code processes/first-slice.bpmn}, process key
 * {@value #PROCESS_KEY}). The BPMN source of truth for design is {@code docs/process/first-slice.bpmn};
 * the classpath copy is what the core deploys.
 */
public final class FirstSliceProcess {

    /** Process definition key. */
    public static final String PROCESS_KEY = "mvpArticleCycle";

    /** Classpath location of the BPMN the core deploys. */
    public static final String RESOURCE = "processes/first-slice.bpmn";

    /** Resource name inside a deployment; the engine requires the {@code .bpmn} suffix. */
    public static final String RESOURCE_NAME = "first-slice.bpmn";

    /** Prefix of the deployment name; a short content hash follows it. */
    public static final String DEPLOYMENT_PREFIX = "first-slice-";

    /** User task of the author: draft and self-check (article state DRAFT). */
    public static final String TASK_DRAFT = "tDraft";

    /** User task of an editor from the pool: review (article state REVIEW). */
    public static final String TASK_REVIEW = "tReview";

    /** Start variable: article id, also the business key. */
    public static final String VAR_ARTICLE_ID = "articleId";

    /** Start variable: membership id of the author; the draft task is assigned to it. */
    public static final String VAR_AUTHOR_ID = "authorId";

    /** Start variable: office id, also the tenant id; candidate groups are {@code <officeId>:editor}. */
    public static final String VAR_OFFICE_ID = "officeId";

    /** Variable set when the review task completes: {@code closeMeaning} or {@code return}. */
    public static final String VAR_REVIEW_DECISION = "reviewDecision";

    private FirstSliceProcess() {
    }
}
