// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.security;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ArticleProfile;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.Event;
import com.digitilius.editoriallab.entity.Digest;
import com.digitilius.editoriallab.entity.DigestItem;
import com.digitilius.editoriallab.entity.Dictionary;
import com.digitilius.editoriallab.entity.DictionaryEntry;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Export;
import com.digitilius.editoriallab.entity.Anchor;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.Finding;
import com.digitilius.editoriallab.entity.Discussion;
import com.digitilius.editoriallab.entity.SourceDocument;
import com.digitilius.editoriallab.entity.ChatMessage;
import com.digitilius.editoriallab.entity.EditorialMemory;
import com.digitilius.editoriallab.entity.Source;
import com.digitilius.editoriallab.entity.ArticlePublication;
import com.digitilius.editoriallab.entity.GlossaryDecision;
import com.digitilius.editoriallab.entity.PublicationTarget;
import com.digitilius.editoriallab.entity.ReleaseDecision;
import com.digitilius.editoriallab.entity.WorkAction;
import com.digitilius.editoriallab.entity.Import;
import com.digitilius.editoriallab.entity.Media;
import com.digitilius.editoriallab.entity.ModelConnection;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.OfficeProcess;
import com.digitilius.editoriallab.entity.OfficeSettings;
import com.digitilius.editoriallab.entity.User;
import io.jmix.security.model.EntityAttributePolicyAction;
import io.jmix.security.model.EntityPolicyAction;
import io.jmix.security.model.SecurityScope;
import io.jmix.security.role.annotation.EntityAttributePolicy;
import io.jmix.security.role.annotation.EntityPolicy;
import io.jmix.security.role.annotation.ResourceRole;

/**
 * Member role for the API: read access to the offices the user belongs to, their dictionaries and
 * the user's own profile.
 * <p>
 * The office scoping itself is provided by the {@code isolation} row-level role. The same role
 * narrows UPDATE on {@code User} to the user's own record, so {@code PATCH /me} works while other
 * users cannot be changed. Reading user records is not restricted by the role and is scoped by the
 * API layer.
 */
@ResourceRole(name = "Member", code = MemberRole.CODE, scope = SecurityScope.API)
public interface MemberRole {

    String CODE = "member";

    @EntityPolicy(entityClass = EditorialOffice.class, actions = {EntityPolicyAction.READ})
    @EntityPolicy(entityClass = Membership.class, actions = {EntityPolicyAction.READ})
    @EntityPolicy(entityClass = OfficeSettings.class, actions = {EntityPolicyAction.READ})
    @EntityPolicy(entityClass = Dictionary.class, actions = {EntityPolicyAction.READ})
    @EntityPolicy(entityClass = DictionaryEntry.class, actions = {EntityPolicyAction.READ})
    @EntityPolicy(entityClass = ArticleProfile.class, actions = {EntityPolicyAction.READ})
    @EntityPolicy(entityClass = Article.class,
            actions = {EntityPolicyAction.READ, EntityPolicyAction.CREATE, EntityPolicyAction.UPDATE})
    @EntityAttributePolicy(entityClass = Article.class, attributes = "*",
            action = EntityAttributePolicyAction.VIEW)
    @EntityAttributePolicy(entityClass = Article.class, attributes = "*",
            action = EntityAttributePolicyAction.MODIFY)
    @EntityPolicy(entityClass = TextVersion.class, actions = {EntityPolicyAction.READ, EntityPolicyAction.CREATE})
    @EntityAttributePolicy(entityClass = TextVersion.class, attributes = "*",
            action = EntityAttributePolicyAction.VIEW)
    @EntityAttributePolicy(entityClass = TextVersion.class, attributes = "*",
            action = EntityAttributePolicyAction.MODIFY)
    @EntityPolicy(entityClass = Event.class, actions = {EntityPolicyAction.READ, EntityPolicyAction.CREATE})
    @EntityAttributePolicy(entityClass = Event.class, attributes = "*",
            action = EntityAttributePolicyAction.VIEW)
    @EntityAttributePolicy(entityClass = Event.class, attributes = "*",
            action = EntityAttributePolicyAction.MODIFY)
    @EntityPolicy(entityClass = Media.class, actions = {EntityPolicyAction.READ, EntityPolicyAction.CREATE})
    @EntityAttributePolicy(entityClass = Media.class, attributes = "*",
            action = EntityAttributePolicyAction.VIEW)
    @EntityAttributePolicy(entityClass = Media.class, attributes = "*",
            action = EntityAttributePolicyAction.MODIFY)
    @EntityPolicy(entityClass = Import.class,
            actions = {EntityPolicyAction.READ, EntityPolicyAction.CREATE, EntityPolicyAction.UPDATE})
    @EntityAttributePolicy(entityClass = Import.class, attributes = "*",
            action = EntityAttributePolicyAction.VIEW)
    @EntityAttributePolicy(entityClass = Import.class, attributes = "*",
            action = EntityAttributePolicyAction.MODIFY)
    @EntityPolicy(entityClass = Export.class, actions = {EntityPolicyAction.READ, EntityPolicyAction.CREATE})
    @EntityAttributePolicy(entityClass = Export.class, attributes = "*",
            action = EntityAttributePolicyAction.VIEW)
    @EntityAttributePolicy(entityClass = Export.class, attributes = "*",
            action = EntityAttributePolicyAction.MODIFY)
    @EntityPolicy(entityClass = Digest.class, actions = {EntityPolicyAction.READ})
    @EntityAttributePolicy(entityClass = Digest.class, attributes = "*",
            action = EntityAttributePolicyAction.VIEW)
    @EntityPolicy(entityClass = DigestItem.class, actions = {EntityPolicyAction.READ})
    @EntityAttributePolicy(entityClass = DigestItem.class, attributes = "*",
            action = EntityAttributePolicyAction.VIEW)
    @EntityPolicy(entityClass = OfficeProcess.class, actions = {EntityPolicyAction.READ})
    @EntityAttributePolicy(entityClass = OfficeProcess.class, attributes = "*",
            action = EntityAttributePolicyAction.VIEW)
    @EntityPolicy(entityClass = WorkAction.class, actions = {EntityPolicyAction.READ})
    @EntityAttributePolicy(entityClass = WorkAction.class, attributes = "*",
            action = EntityAttributePolicyAction.VIEW)
    @EntityPolicy(entityClass = ReleaseDecision.class, actions = {
            EntityPolicyAction.READ, EntityPolicyAction.CREATE})
    @EntityAttributePolicy(entityClass = ReleaseDecision.class, attributes = "*",
            action = EntityAttributePolicyAction.VIEW)
    @EntityAttributePolicy(entityClass = ReleaseDecision.class, attributes = "*",
            action = EntityAttributePolicyAction.MODIFY)
    @EntityPolicy(entityClass = ArticlePublication.class, actions = {EntityPolicyAction.READ})
    @EntityAttributePolicy(entityClass = ArticlePublication.class, attributes = "*",
            action = EntityAttributePolicyAction.VIEW)
    @EntityPolicy(entityClass = GlossaryDecision.class, actions = {
            EntityPolicyAction.READ, EntityPolicyAction.CREATE})
    @EntityAttributePolicy(entityClass = GlossaryDecision.class, attributes = "*",
            action = EntityAttributePolicyAction.VIEW)
    @EntityAttributePolicy(entityClass = GlossaryDecision.class, attributes = "*",
            action = EntityAttributePolicyAction.MODIFY)
    @EntityPolicy(entityClass = PublicationTarget.class, actions = {EntityPolicyAction.READ})
    @EntityAttributePolicy(entityClass = PublicationTarget.class, attributes = "*",
            action = EntityAttributePolicyAction.VIEW)
    @EntityPolicy(entityClass = CheckRun.class, actions = {EntityPolicyAction.READ, EntityPolicyAction.CREATE})
    @EntityAttributePolicy(entityClass = CheckRun.class, attributes = "*",
            action = EntityAttributePolicyAction.VIEW)
    @EntityAttributePolicy(entityClass = CheckRun.class, attributes = "*",
            action = EntityAttributePolicyAction.MODIFY)
    @EntityPolicy(entityClass = Finding.class,
            actions = {EntityPolicyAction.READ, EntityPolicyAction.CREATE, EntityPolicyAction.UPDATE})
    @EntityAttributePolicy(entityClass = Finding.class, attributes = "*",
            action = EntityAttributePolicyAction.VIEW)
    @EntityAttributePolicy(entityClass = Finding.class, attributes = "*",
            action = EntityAttributePolicyAction.MODIFY)
    @EntityPolicy(entityClass = Anchor.class, actions = {EntityPolicyAction.READ, EntityPolicyAction.CREATE})
    @EntityAttributePolicy(entityClass = Anchor.class, attributes = "*",
            action = EntityAttributePolicyAction.VIEW)
    @EntityAttributePolicy(entityClass = Anchor.class, attributes = "*",
            action = EntityAttributePolicyAction.MODIFY)
    @EntityPolicy(entityClass = Source.class, actions = {EntityPolicyAction.READ})
    @EntityAttributePolicy(entityClass = Source.class, attributes = "*",
            action = EntityAttributePolicyAction.VIEW)
    @EntityPolicy(entityClass = Discussion.class,
            actions = {EntityPolicyAction.READ, EntityPolicyAction.CREATE})
    @EntityAttributePolicy(entityClass = Discussion.class, attributes = "*",
            action = EntityAttributePolicyAction.VIEW)
    @EntityAttributePolicy(entityClass = Discussion.class, attributes = "*",
            action = EntityAttributePolicyAction.MODIFY)
    @EntityPolicy(entityClass = SourceDocument.class, actions = {
            EntityPolicyAction.READ, EntityPolicyAction.CREATE, EntityPolicyAction.DELETE})
    @EntityAttributePolicy(entityClass = SourceDocument.class, attributes = "*",
            action = EntityAttributePolicyAction.VIEW)
    @EntityAttributePolicy(entityClass = SourceDocument.class, attributes = "*",
            action = EntityAttributePolicyAction.MODIFY)
    @EntityPolicy(entityClass = ChatMessage.class, actions = {
            EntityPolicyAction.READ, EntityPolicyAction.CREATE, EntityPolicyAction.UPDATE})
    @EntityAttributePolicy(entityClass = ChatMessage.class, attributes = "*",
            action = EntityAttributePolicyAction.VIEW)
    @EntityAttributePolicy(entityClass = ChatMessage.class, attributes = "*",
            action = EntityAttributePolicyAction.MODIFY)
    @EntityPolicy(entityClass = EditorialMemory.class,
            actions = {EntityPolicyAction.READ, EntityPolicyAction.CREATE})
    @EntityAttributePolicy(entityClass = EditorialMemory.class, attributes = "*",
            action = EntityAttributePolicyAction.VIEW)
    @EntityAttributePolicy(entityClass = EditorialMemory.class, attributes = "*",
            action = EntityAttributePolicyAction.MODIFY)
    @EntityPolicy(entityClass = User.class, actions = {EntityPolicyAction.READ, EntityPolicyAction.UPDATE})
    @EntityPolicy(entityClass = ModelConnection.class, actions = {EntityPolicyAction.READ})
    @EntityAttributePolicy(entityClass = ModelConnection.class, attributes = "*",
            action = EntityAttributePolicyAction.VIEW)
    void read();
}
