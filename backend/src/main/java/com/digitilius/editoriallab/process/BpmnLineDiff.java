// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.process;

import java.util.ArrayList;
import java.util.List;

/**
 * Line-oriented unified diff for BPMN XML (LF-normalized lines, no external diff library).
 */
public final class BpmnLineDiff {

    public static final String NO_DIFFERENCES = "Различий нет";

    private static final int MAX_OUTPUT_LINES = 5000;
    private static final String TRUNCATION_NOTE = "… (вывод обрезан)";

    private BpmnLineDiff() {
    }

    public static String unified(String left, String right) {
        String normalizedLeft = normalize(left);
        String normalizedRight = normalize(right);
        if (normalizedLeft.equals(normalizedRight)) {
            return NO_DIFFERENCES;
        }

        String[] leftLines = normalizedLeft.split("\n", -1);
        String[] rightLines = normalizedRight.split("\n", -1);
        List<LineOp> operations = diffLines(leftLines, rightLines);

        List<String> output = new ArrayList<>(Math.min(operations.size(), MAX_OUTPUT_LINES + 1));
        for (LineOp operation : operations) {
            if (output.size() >= MAX_OUTPUT_LINES) {
                output.add(TRUNCATION_NOTE);
                break;
            }
            output.add(switch (operation.kind) {
                case EQUAL -> " " + operation.line;
                case DELETE -> "-" + operation.line;
                case INSERT -> "+" + operation.line;
            });
        }
        return String.join("\n", output);
    }

    private static String normalize(String text) {
        if (text == null) {
            return "";
        }
        return text.replace("\r\n", "\n").replace('\r', '\n');
    }

    private static List<LineOp> diffLines(String[] leftLines, String[] rightLines) {
        int leftCount = leftLines.length;
        int rightCount = rightLines.length;
        int[][] lcsLength = new int[leftCount + 1][rightCount + 1];
        for (int i = leftCount - 1; i >= 0; i--) {
            for (int j = rightCount - 1; j >= 0; j--) {
                if (leftLines[i].equals(rightLines[j])) {
                    lcsLength[i][j] = lcsLength[i + 1][j + 1] + 1;
                } else {
                    lcsLength[i][j] = Math.max(lcsLength[i + 1][j], lcsLength[i][j + 1]);
                }
            }
        }

        List<LineOp> operations = new ArrayList<>(leftCount + rightCount);
        int i = 0;
        int j = 0;
        while (i < leftCount && j < rightCount) {
            if (leftLines[i].equals(rightLines[j])) {
                operations.add(LineOp.equal(leftLines[i]));
                i++;
                j++;
            } else if (lcsLength[i + 1][j] >= lcsLength[i][j + 1]) {
                operations.add(LineOp.delete(leftLines[i]));
                i++;
            } else {
                operations.add(LineOp.insert(rightLines[j]));
                j++;
            }
        }
        while (i < leftCount) {
            operations.add(LineOp.delete(leftLines[i++]));
        }
        while (j < rightCount) {
            operations.add(LineOp.insert(rightLines[j++]));
        }
        return operations;
    }

    private enum OpKind {
        EQUAL, DELETE, INSERT
    }

    private record LineOp(OpKind kind, String line) {
        static LineOp equal(String line) {
            return new LineOp(OpKind.EQUAL, line);
        }

        static LineOp delete(String line) {
            return new LineOp(OpKind.DELETE, line);
        }

        static LineOp insert(String line) {
            return new LineOp(OpKind.INSERT, line);
        }
    }
}
