// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process.validation;

/**
 * Stable issue codes for BPMN validation JSON ({@code ProcessVersion.validationResult}).
 */
public final class BpmnValidationCodes {

    public static final String V1 = "V1";
    public static final String V2 = "V2";
    public static final String V3 = "V3";
    public static final String V4 = "V4";
    public static final String V5 = "V5";
    public static final String V6 = "V6";
    public static final String V7 = "V7";
    public static final String V8 = "V8";
    public static final String V9 = "V9";
    public static final String SIZE = "SIZE";

    public static final String DI_MISSING_SHAPE = "DI_MISSING_SHAPE";
    public static final String EDITLAB_EXECUTOR_MISMATCH = "EDITLAB_EXECUTOR_MISMATCH";
    public static final String EDITLAB_UNKNOWN_EXECUTOR = "EDITLAB_UNKNOWN_EXECUTOR";
    public static final String EDITLAB_UNKNOWN_POOL = "EDITLAB_UNKNOWN_POOL";

    private BpmnValidationCodes() {
    }
}
