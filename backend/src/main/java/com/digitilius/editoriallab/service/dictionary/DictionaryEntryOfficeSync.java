// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.service.dictionary;

import com.digitilius.editoriallab.entity.Dictionary;
import com.digitilius.editoriallab.entity.DictionaryEntry;

public final class DictionaryEntryOfficeSync {

    private DictionaryEntryOfficeSync() {}

    public static void syncOffice(DictionaryEntry entry, Dictionary dictionary) {
        if (entry == null || dictionary == null) {
            return;
        }
        entry.setDictionary(dictionary);
        entry.setOffice(dictionary.getOffice());
    }
}