// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.entity;

import io.jmix.core.Metadata;
import io.jmix.core.metamodel.model.MetaClass;
import io.jmix.core.metamodel.model.MetaProperty;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class MetamodelBooleanAttributesTest {

    @Autowired
    Metadata metadata;

    @Test
    void noEditlabBooleanPropertyIsMandatory() {
        List<String> violations = new ArrayList<>();
        for (MetaClass metaClass : metadata.getSession().getClasses()) {
            if (!metaClass.getName().startsWith("editlab_")) {
                continue;
            }
            for (MetaProperty property : metaClass.getProperties()) {
                if (!Boolean.class.equals(property.getJavaType())) {
                    continue;
                }
                if (property.isMandatory()) {
                    violations.add(metaClass.getName() + "." + property.getName());
                }
            }
        }
        assertThat(violations).isEmpty();
    }
}