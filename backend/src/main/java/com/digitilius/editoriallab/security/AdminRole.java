// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.security;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.entity.ChatMessage;
import com.digitilius.editoriallab.entity.CheckRun;
import com.digitilius.editoriallab.entity.ArticleProfile;
import com.digitilius.editoriallab.entity.Export;
import com.digitilius.editoriallab.entity.Import;
import com.digitilius.editoriallab.entity.Invite;
import com.digitilius.editoriallab.entity.InviteRedemption;
import com.digitilius.editoriallab.entity.LlmTrace;
import com.digitilius.editoriallab.entity.Media;
import com.digitilius.editoriallab.entity.ModelConnection;
import com.digitilius.editoriallab.entity.ProcessDefinition;
import com.digitilius.editoriallab.entity.ProcessVersion;
import com.digitilius.editoriallab.entity.Prompt;
import com.digitilius.editoriallab.entity.PromptVersion;
import com.digitilius.editoriallab.entity.Styleguide;
import com.digitilius.editoriallab.entity.UsageRecord;
import com.digitilius.editoriallab.entity.TextVersion;
import com.digitilius.editoriallab.entity.Dictionary;
import com.digitilius.editoriallab.entity.DictionaryEntry;
import com.digitilius.editoriallab.entity.EditorialOffice;
import com.digitilius.editoriallab.entity.Membership;
import com.digitilius.editoriallab.entity.ArticlePublication;
import com.digitilius.editoriallab.entity.Digest;
import com.digitilius.editoriallab.entity.DigestItem;
import com.digitilius.editoriallab.entity.OfficeFeedSource;
import com.digitilius.editoriallab.entity.PublicationTarget;
import com.digitilius.editoriallab.entity.OfficeProcess;
import com.digitilius.editoriallab.entity.OfficeSettings;
import com.digitilius.editoriallab.entity.User;
import io.jmix.security.model.EntityAttributePolicyAction;
import io.jmix.security.model.EntityPolicyAction;
import io.jmix.security.model.SecurityScope;
import io.jmix.security.role.annotation.EntityAttributePolicy;
import io.jmix.security.role.annotation.EntityPolicy;
import io.jmix.security.role.annotation.ResourceRole;
import io.jmix.securityflowui.role.annotation.MenuPolicy;
import io.jmix.securityflowui.role.annotation.ViewPolicy;

/**
 * Administrator role for the Jmix UI.
 * <p>
 * Gives full access to the step 1.2 entities and screens and is <em>not</em> combined with the
 * {@code isolation} row-level role, so an administrator sees the data of all offices.
 */
@ResourceRole(name = "Admin", code = AdminRole.CODE, scope = SecurityScope.UI)
public interface AdminRole {

    String CODE = "admin";

    @EntityPolicy(entityClass = EditorialOffice.class, actions = {EntityPolicyAction.ALL})
    @EntityPolicy(entityClass = Membership.class, actions = {EntityPolicyAction.ALL})
    @EntityPolicy(entityClass = OfficeProcess.class, actions = {EntityPolicyAction.ALL})
    @EntityPolicy(entityClass = OfficeFeedSource.class, actions = {EntityPolicyAction.ALL})
    @EntityPolicy(entityClass = PublicationTarget.class, actions = {EntityPolicyAction.ALL})
    @EntityPolicy(entityClass = ArticlePublication.class, actions = {EntityPolicyAction.ALL})
    @EntityPolicy(entityClass = Digest.class, actions = {EntityPolicyAction.ALL})
    @EntityPolicy(entityClass = DigestItem.class, actions = {EntityPolicyAction.ALL})
    @EntityPolicy(entityClass = OfficeSettings.class, actions = {EntityPolicyAction.ALL})
    @EntityPolicy(entityClass = Dictionary.class, actions = {EntityPolicyAction.ALL})
    @EntityPolicy(entityClass = DictionaryEntry.class, actions = {EntityPolicyAction.ALL})
    @EntityPolicy(entityClass = ArticleProfile.class, actions = {EntityPolicyAction.ALL})
    @EntityPolicy(entityClass = Article.class, actions = {EntityPolicyAction.ALL})
    @EntityPolicy(entityClass = TextVersion.class, actions = {EntityPolicyAction.ALL})
    @EntityPolicy(entityClass = Media.class, actions = {EntityPolicyAction.ALL})
    @EntityPolicy(entityClass = Import.class, actions = {EntityPolicyAction.ALL})
    @EntityPolicy(entityClass = Export.class, actions = {EntityPolicyAction.ALL})
    @EntityPolicy(entityClass = User.class, actions = {EntityPolicyAction.ALL})
    @EntityPolicy(entityClass = Invite.class, actions = {EntityPolicyAction.ALL})
    @EntityPolicy(entityClass = InviteRedemption.class, actions = {EntityPolicyAction.READ})
    @EntityPolicy(entityClass = ModelConnection.class, actions = {EntityPolicyAction.ALL})
    @EntityPolicy(entityClass = Styleguide.class, actions = {EntityPolicyAction.ALL})
    @EntityPolicy(entityClass = UsageRecord.class, actions = {EntityPolicyAction.ALL})
    @EntityPolicy(entityClass = ProcessDefinition.class, actions = {EntityPolicyAction.ALL})
    @EntityPolicy(entityClass = ProcessVersion.class, actions = {EntityPolicyAction.ALL})
    @EntityPolicy(entityClass = Prompt.class, actions = {EntityPolicyAction.ALL})
    @EntityPolicy(entityClass = PromptVersion.class, actions = {EntityPolicyAction.ALL})
    @EntityPolicy(entityClass = CheckRun.class, actions = {EntityPolicyAction.READ})
    @EntityPolicy(entityClass = ChatMessage.class, actions = {EntityPolicyAction.READ})
    @EntityPolicy(entityClass = LlmTrace.class, actions = {EntityPolicyAction.READ})
    @EntityAttributePolicy(entityClass = EditorialOffice.class, attributes = "*", action = EntityAttributePolicyAction.MODIFY)
    @EntityAttributePolicy(entityClass = Membership.class, attributes = "*", action = EntityAttributePolicyAction.MODIFY)
    @EntityAttributePolicy(entityClass = OfficeProcess.class, attributes = "*",
            action = EntityAttributePolicyAction.MODIFY)
    @EntityAttributePolicy(entityClass = OfficeFeedSource.class, attributes = "*",
            action = EntityAttributePolicyAction.MODIFY)
    @EntityAttributePolicy(entityClass = PublicationTarget.class, attributes = "*",
            action = EntityAttributePolicyAction.MODIFY)
    @EntityAttributePolicy(entityClass = ArticlePublication.class, attributes = "*",
            action = EntityAttributePolicyAction.MODIFY)
    @EntityAttributePolicy(entityClass = Digest.class, attributes = "*",
            action = EntityAttributePolicyAction.MODIFY)
    @EntityAttributePolicy(entityClass = DigestItem.class, attributes = "*",
            action = EntityAttributePolicyAction.MODIFY)
    @EntityAttributePolicy(entityClass = OfficeSettings.class, attributes = "*", action = EntityAttributePolicyAction.MODIFY)
    @EntityAttributePolicy(entityClass = Dictionary.class, attributes = "*", action = EntityAttributePolicyAction.MODIFY)
    @EntityAttributePolicy(entityClass = DictionaryEntry.class, attributes = "*", action = EntityAttributePolicyAction.MODIFY)
    @EntityAttributePolicy(entityClass = ArticleProfile.class, attributes = "*", action = EntityAttributePolicyAction.MODIFY)
    @EntityAttributePolicy(entityClass = Article.class, attributes = "*", action = EntityAttributePolicyAction.MODIFY)
    @EntityAttributePolicy(entityClass = TextVersion.class, attributes = "*", action = EntityAttributePolicyAction.MODIFY)
    @EntityAttributePolicy(entityClass = Media.class, attributes = "*", action = EntityAttributePolicyAction.MODIFY)
    @EntityAttributePolicy(entityClass = Import.class, attributes = "*", action = EntityAttributePolicyAction.MODIFY)
    @EntityAttributePolicy(entityClass = Export.class, attributes = "*", action = EntityAttributePolicyAction.MODIFY)
    @EntityAttributePolicy(entityClass = User.class, attributes = "*", action = EntityAttributePolicyAction.MODIFY)
    @EntityAttributePolicy(entityClass = Invite.class, attributes = "*", action = EntityAttributePolicyAction.MODIFY)
    @EntityAttributePolicy(entityClass = InviteRedemption.class, attributes = "*",
            action = EntityAttributePolicyAction.VIEW)
    @EntityAttributePolicy(entityClass = ModelConnection.class, attributes = "*",
            action = EntityAttributePolicyAction.MODIFY)
    @EntityAttributePolicy(entityClass = Styleguide.class, attributes = "*",
            action = EntityAttributePolicyAction.MODIFY)
    @EntityAttributePolicy(entityClass = UsageRecord.class, attributes = "*",
            action = EntityAttributePolicyAction.MODIFY)
    @EntityAttributePolicy(entityClass = ProcessDefinition.class, attributes = "*",
            action = EntityAttributePolicyAction.MODIFY)
    @EntityAttributePolicy(entityClass = ProcessVersion.class, attributes = "*",
            action = EntityAttributePolicyAction.MODIFY)
    @EntityAttributePolicy(entityClass = Prompt.class, attributes = "*", action = EntityAttributePolicyAction.MODIFY)
    @EntityAttributePolicy(entityClass = PromptVersion.class, attributes = "*",
            action = EntityAttributePolicyAction.MODIFY)
    @EntityAttributePolicy(entityClass = CheckRun.class, attributes = "*",
            action = EntityAttributePolicyAction.VIEW)
    @EntityAttributePolicy(entityClass = ChatMessage.class, attributes = "*",
            action = EntityAttributePolicyAction.VIEW)
    @EntityAttributePolicy(entityClass = LlmTrace.class, attributes = "*",
            action = EntityAttributePolicyAction.VIEW)
    @ViewPolicy(viewIds = {
            "editlab_User.list",
            "editlab_User.detail",
            "editlab_EditorialOffice.list",
            "editlab_EditorialOffice.detail",
            "editlab_Membership.list",
            "editlab_Membership.detail",
            "editlab_UserMembershipInvite.detail",
            "editlab_Prompt.list",
            "editlab_Prompt.detail",
            "editlab_PromptVersion.detail",
            "editlab_LlmTrace.list",
            "editlab_LlmTrace.detail",
            "editlab_UsageRecord.list",
            "editlab_Processes",
            "editlab_OfficeProcess.list",
            "editlab_OfficeProcess.detail",
            "editlab_OfficeFeedSource.list",
            "editlab_OfficeFeedSource.detail",
            "editlab_PublicationTarget.list",
            "editlab_PublicationTarget.detail",
            "editlab_Digest.list",
            "editlab_Digest.detail",
            "editlab_DigestItem.detail",
            "editlab_ProcessBpmnEditor",
            "editlab_ModelConnection.list",
            "editlab_ModelConnection.detail",
            "editlab_Styleguide.list",
            "editlab_Styleguide.detail",
            "editlab_Dictionary.list",
            "editlab_Dictionary.detail",
            "editlab_DictionaryEntry.detail",
            "editlab_CheckRun.list",
            "editlab_Article.list",
            "editlab_Article.detail",
            "editlab_Invite.list",
            "editlab_Invite.detail"
    })
    @MenuPolicy(menuIds = {
            "application",
            "menu.group.officesUsers",
            "menu.group.processesChecks",
            "menu.group.llmPrompts",
            "editlab_User.list",
            "editlab_EditorialOffice.list",
            "editlab_Styleguide.list",
            "editlab_Dictionary.list",
            "editlab_Membership.list",
            "editlab_Invite.list",
            "editlab_Prompt.list",
            "editlab_LlmTrace.list",
            "editlab_UsageRecord.list",
            "editlab_Processes",
            "editlab_OfficeProcess.list",
            "editlab_OfficeFeedSource.list",
            "editlab_PublicationTarget.list",
            "editlab_Digest.list",
            "editlab_ModelConnection.list",
            "editlab_CheckRun.list",
            "editlab_Article.list",
            "dllm_LlmConnection.list"
    })
    void admin();
}
