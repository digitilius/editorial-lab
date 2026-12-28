// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.security;

import com.digitilius.editoriallab.entity.ArticlePublication;
import com.digitilius.editoriallab.entity.Digest;
import com.digitilius.editoriallab.entity.DigestItem;
import com.digitilius.editoriallab.entity.Dictionary;
import com.digitilius.editoriallab.entity.DictionaryEntry;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.EditorialMemory;
import com.digitilius.editoriallab.entity.ModelConnection;
import com.digitilius.editoriallab.entity.OfficeSettings;
import com.digitilius.editoriallab.entity.PublicationTarget;
import com.digitilius.editoriallab.entity.UsageRecord;
import io.jmix.security.model.EntityAttributePolicyAction;
import io.jmix.security.model.EntityPolicyAction;
import io.jmix.security.model.SecurityScope;
import io.jmix.security.role.annotation.EntityAttributePolicy;
import io.jmix.security.role.annotation.EntityPolicy;
import io.jmix.security.role.annotation.ResourceRole;

/**
 * Editor role for the API: everything a member can do plus modification of dictionaries,
 * dictionary entries and office settings.
 * <p>
 * The role extends {@link MemberRole}, so the member read policies are part of this role. The
 * {@code isolation} row-level role still limits writes to offices with an active membership.
 */
@ResourceRole(name = "Editor", code = EditorRole.CODE, scope = SecurityScope.API)
public interface EditorRole extends MemberRole {

    String CODE = "editor";

    @EntityPolicy(entityClass = ArticlePublication.class, actions = {
            EntityPolicyAction.CREATE, EntityPolicyAction.UPDATE})
    @EntityAttributePolicy(entityClass = ArticlePublication.class, attributes = "*",
            action = EntityAttributePolicyAction.MODIFY)
    @EntityPolicy(entityClass = Digest.class, actions = {EntityPolicyAction.UPDATE})
    @EntityAttributePolicy(entityClass = Digest.class, attributes = "*",
            action = EntityAttributePolicyAction.MODIFY)
    @EntityPolicy(entityClass = DigestItem.class, actions = {EntityPolicyAction.UPDATE})
    @EntityAttributePolicy(entityClass = DigestItem.class, attributes = "*",
            action = EntityAttributePolicyAction.MODIFY)
    @EntityPolicy(entityClass = Dictionary.class,
            actions = {EntityPolicyAction.CREATE, EntityPolicyAction.UPDATE, EntityPolicyAction.DELETE})
    @EntityPolicy(entityClass = DictionaryEntry.class,
            actions = {EntityPolicyAction.CREATE, EntityPolicyAction.UPDATE, EntityPolicyAction.DELETE})
    @EntityPolicy(entityClass = EditorialOffice.class, actions = {EntityPolicyAction.UPDATE})
    @EntityAttributePolicy(entityClass = EditorialOffice.class, attributes = "workMode",
            action = EntityAttributePolicyAction.MODIFY)
    @EntityPolicy(entityClass = OfficeSettings.class,
            actions = {EntityPolicyAction.CREATE, EntityPolicyAction.UPDATE, EntityPolicyAction.DELETE})
    @EntityPolicy(entityClass = EditorialMemory.class,
            actions = {EntityPolicyAction.CREATE, EntityPolicyAction.DELETE})
    @EntityPolicy(entityClass = ModelConnection.class, actions = {
            EntityPolicyAction.CREATE, EntityPolicyAction.UPDATE, EntityPolicyAction.DELETE})
    @EntityAttributePolicy(entityClass = ModelConnection.class, attributes = "*",
            action = EntityAttributePolicyAction.MODIFY)
    @EntityPolicy(entityClass = PublicationTarget.class, actions = {
            EntityPolicyAction.CREATE, EntityPolicyAction.UPDATE, EntityPolicyAction.DELETE})
    @EntityAttributePolicy(entityClass = PublicationTarget.class, attributes = "*",
            action = EntityAttributePolicyAction.MODIFY)
    @EntityAttributePolicy(entityClass = OfficeSettings.class, attributes = "llmTraceEnabled",
            action = EntityAttributePolicyAction.VIEW)
    @EntityPolicy(entityClass = UsageRecord.class, actions = {EntityPolicyAction.READ})
    @EntityAttributePolicy(entityClass = UsageRecord.class, attributes = "*",
            action = EntityAttributePolicyAction.VIEW)
    void modifyDictionariesAndSettings();
}
