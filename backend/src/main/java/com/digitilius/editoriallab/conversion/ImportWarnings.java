// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.conversion;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Collects user-facing import warnings (in Russian, like the rest of the UI); repeated warnings are
 * reported once with a count.
 */
final class ImportWarnings {

    static final String RAW_CONTENT = "Удалены вставки в исходном формате (HTML, поля Word)";
    static final String MATH = "Формулы перенесены как обычный текст";
    static final String UNSUPPORTED_LINK = "Ссылки с неподдерживаемым адресом заменены текстом";
    static final String INLINE_IMAGE_DROPPED = "Удалены картинки внутри заголовков, подписей или ссылок";
    static final String CELL_IMAGE_DROPPED = "Удалены картинки внутри таблиц, списков или цитат";
    static final String CELL_SIMPLIFIED = "Содержимое ячеек таблиц упрощено до абзацев";
    static final String LIST_SIMPLIFIED = "Сложное содержимое списков и цитат упрощено до абзацев";
    static final String DEFINITION_LIST = "Списки определений перенесены как абзацы";
    static final String FOOTNOTES = "Сноски перенесены в конец текста";
    static final String TABLE_OF_CONTENTS = "Оглавление удалено";
    static final String UNKNOWN_BLOCK = "Удалены неподдерживаемые элементы";

    private final Map<String, Integer> counts = new LinkedHashMap<>();

    void add(String warning) {
        counts.merge(warning, 1, Integer::sum);
    }

    List<String> list() {
        List<String> result = new ArrayList<>(counts.size());
        counts.forEach((warning, count) -> result.add(count > 1 ? warning + " (" + count + ")" : warning));
        return result;
    }
}
