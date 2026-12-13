// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api.controller;

import com.digitilius.editoriallab.api.dto.DictionaryDto;
import com.digitilius.editoriallab.api.dto.DictionaryEntryDto;
import com.digitilius.editoriallab.api.service.CurrentUserService;
import com.digitilius.editoriallab.api.service.DictionaryApiService;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/offices/{officeId}/dictionaries")
public class OfficeDictionaryController {

    private final CurrentUserService currentUserService;
    private final DictionaryApiService dictionaryApiService;

    public OfficeDictionaryController(CurrentUserService currentUserService,
                                      DictionaryApiService dictionaryApiService) {
        this.currentUserService = currentUserService;
        this.dictionaryApiService = dictionaryApiService;
    }

    @GetMapping
    public List<DictionaryDto> listDictionaries(@PathVariable UUID officeId) {
        return dictionaryApiService.listDictionaries(currentUserService.requireUserId(), officeId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public DictionaryDto createDictionary(@PathVariable UUID officeId, @RequestBody DictionaryDto body) {
        return dictionaryApiService.createDictionary(currentUserService.requireUserId(), officeId, body);
    }

    @PatchMapping("/{dictionaryId}")
    public DictionaryDto patchDictionary(@PathVariable UUID officeId,
                                         @PathVariable UUID dictionaryId,
                                         @RequestBody DictionaryDto body) {
        return dictionaryApiService.patchDictionary(
                currentUserService.requireUserId(), officeId, dictionaryId, body);
    }

    @DeleteMapping("/{dictionaryId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteDictionary(@PathVariable UUID officeId, @PathVariable UUID dictionaryId) {
        dictionaryApiService.deleteDictionary(currentUserService.requireUserId(), officeId, dictionaryId);
    }

    @GetMapping("/{dictionaryId}/entries")
    public List<DictionaryEntryDto> listEntries(@PathVariable UUID officeId,
                                                @PathVariable UUID dictionaryId,
                                                @RequestParam(required = false) String q) {
        return dictionaryApiService.listEntries(
                currentUserService.requireUserId(), officeId, dictionaryId, q);
    }

    @PostMapping("/{dictionaryId}/entries")
    @ResponseStatus(HttpStatus.CREATED)
    public DictionaryEntryDto createEntry(@PathVariable UUID officeId,
                                          @PathVariable UUID dictionaryId,
                                          @RequestBody DictionaryEntryDto body) {
        return dictionaryApiService.createEntry(
                currentUserService.requireUserId(), officeId, dictionaryId, body);
    }

    @PatchMapping("/{dictionaryId}/entries/{entryId}")
    public DictionaryEntryDto patchEntry(@PathVariable UUID officeId,
                                         @PathVariable UUID dictionaryId,
                                         @PathVariable UUID entryId,
                                         @RequestBody DictionaryEntryDto body) {
        return dictionaryApiService.patchEntry(
                currentUserService.requireUserId(), officeId, dictionaryId, entryId, body);
    }

    @DeleteMapping("/{dictionaryId}/entries/{entryId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteEntry(@PathVariable UUID officeId,
                            @PathVariable UUID dictionaryId,
                            @PathVariable UUID entryId) {
        dictionaryApiService.deleteEntry(
                currentUserService.requireUserId(), officeId, dictionaryId, entryId);
    }
}