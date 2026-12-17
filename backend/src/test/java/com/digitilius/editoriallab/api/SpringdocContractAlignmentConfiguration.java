// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.responses.ApiResponses;
import org.openapitools.jackson.nullable.JsonNullable;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.lang.Nullable;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Aligns springdoc output with the API contract for CI oasdiff comparison (springdoc-openapi 3.2).
 * Loaded only in {@link SpringdocOpenApiContractTest}; production keeps springdoc disabled.
 */
@TestConfiguration
public class SpringdocContractAlignmentConfiguration {

    private static final String GENERATED_MODEL_PACKAGE = "com.digitilius.editoriallab.api.generated.model.";

    private static final String PROSE_MIRROR_DOC_REF = "document.schema.json";

    private static final Set<String> PROSE_MIRROR_MAP_PROPERTY_NAMES = Set.of("doc", "replacement");

    @Bean
    @Order(Ordered.LOWEST_PRECEDENCE)
    OpenApiCustomizer springdocContractAlignmentCustomizer() {
        return openApi -> {
            ensureProseMirrorDocComponent(openApi);
            if (openApi.getComponents() != null && openApi.getComponents().getSchemas() != null) {
                for (Map.Entry<String, Schema> entry : openApi.getComponents().getSchemas().entrySet()) {
                    alignComponentSchemaFromJavaModel(entry.getKey(), entry.getValue());
                }
            }
            visitAllSchemas(openApi, SpringdocContractAlignmentConfiguration::applyStructuralRules);
        };
    }

    private static void ensureProseMirrorDocComponent(OpenAPI openApi) {
        if (openApi.getComponents() == null) {
            openApi.setComponents(new Components());
        }
        if (openApi.getComponents().getSchemas() == null) {
            openApi.getComponents().setSchemas(new java.util.LinkedHashMap<>());
        }
        if (!openApi.getComponents().getSchemas().containsKey("ProseMirrorDoc")) {
            Schema<?> proseMirrorDoc = new Schema<>();
            proseMirrorDoc.set$ref(PROSE_MIRROR_DOC_REF);
            openApi.getComponents().addSchemas("ProseMirrorDoc", proseMirrorDoc);
        }
    }

    private static void alignComponentSchemaFromJavaModel(String schemaName, Schema<?> schema) {
        Class<?> modelClass;
        try {
            modelClass = Class.forName(GENERATED_MODEL_PACKAGE + schemaName);
        } catch (ClassNotFoundException ignored) {
            return;
        }
        if (schema.getProperties() == null) {
            return;
        }
        for (Map.Entry<String, Schema> prop : schema.getProperties().entrySet()) {
            PropertyBinding binding = resolveProperty(modelClass, prop.getKey());
            if (binding == null) {
                continue;
            }
            boolean jsonNullable = isJsonNullableType(binding.genericType());
            Class<?> unwrapped = unwrappedRawType(binding.genericType());
            Schema<?> propSchema = prop.getValue();
            applyModelPropertyRules(
                    prop.getKey(), propSchema, jsonNullable, binding.javaNullable(), binding.genericType(), unwrapped);
        }
    }

    private static void applyModelPropertyRules(
            String propName,
            Schema<?> schema,
            boolean jsonNullable,
            boolean javaNullable,
            Type genericType,
            Class<?> unwrappedType) {
        if (isStringObjectMap(genericType) && PROSE_MIRROR_MAP_PROPERTY_NAMES.contains(propName)) {
            alignProseMirrorDocRef(schema);
            return;
        }
        if (unwrappedType == Object.class) {
            if (javaNullable) {
                alignFreeFormObject(schema, jsonNullable);
            } else {
                alignPlaceholderObject(schema);
            }
            return;
        }
        if (jsonNullable && isTwoBranchNullableAnyOf(schema)) {
            convertAnyOfToOneOf(schema);
            return;
        }
        if (!jsonNullable) {
            stripOptionalNullability(schema);
        }
    }

    private static void applyStructuralRules(Schema<?> schema) {
        clearInt32Format(schema);
        clearDefaultMaxLength(schema);
    }

    private static void visitAllSchemas(OpenAPI openApi, java.util.function.Consumer<Schema<?>> visitor) {
        if (openApi.getComponents() != null && openApi.getComponents().getSchemas() != null) {
            openApi.getComponents().getSchemas().values().forEach(schema -> visitSchema(schema, visitor));
        }
        if (openApi.getPaths() == null) {
            return;
        }
        for (PathItem pathItem : openApi.getPaths().values()) {
            visitPathItem(pathItem, visitor);
        }
    }

    private static void visitPathItem(PathItem pathItem, java.util.function.Consumer<Schema<?>> visitor) {
        if (pathItem == null) {
            return;
        }
        List<Operation> operations = new ArrayList<>();
        if (pathItem.getGet() != null) {
            operations.add(pathItem.getGet());
        }
        if (pathItem.getPost() != null) {
            operations.add(pathItem.getPost());
        }
        if (pathItem.getPut() != null) {
            operations.add(pathItem.getPut());
        }
        if (pathItem.getPatch() != null) {
            operations.add(pathItem.getPatch());
        }
        if (pathItem.getDelete() != null) {
            operations.add(pathItem.getDelete());
        }
        if (pathItem.getHead() != null) {
            operations.add(pathItem.getHead());
        }
        if (pathItem.getOptions() != null) {
            operations.add(pathItem.getOptions());
        }
        for (Operation operation : operations) {
            if (operation.getParameters() != null) {
                for (Parameter parameter : operation.getParameters()) {
                    if (parameter != null && parameter.getSchema() != null) {
                        visitSchema(parameter.getSchema(), visitor);
                    }
                }
            }
            visitRequestBody(operation.getRequestBody() != null ? operation.getRequestBody().getContent() : null, visitor);
            visitResponses(operation.getResponses(), visitor);
        }
    }

    private static void visitResponses(ApiResponses responses, java.util.function.Consumer<Schema<?>> visitor) {
        if (responses == null) {
            return;
        }
        for (ApiResponse response : responses.values()) {
            if (response != null) {
                visitRequestBody(response.getContent(), visitor);
            }
        }
    }

    private static void visitRequestBody(Content content, java.util.function.Consumer<Schema<?>> visitor) {
        if (content == null) {
            return;
        }
        for (MediaType mediaType : content.values()) {
            if (mediaType != null && mediaType.getSchema() != null) {
                visitSchema(mediaType.getSchema(), visitor);
            }
        }
    }

    private static void visitSchema(Schema<?> schema, java.util.function.Consumer<Schema<?>> visitor) {
        if (schema == null) {
            return;
        }
        visitor.accept(schema);
        if (schema.getItems() != null) {
            visitSchema(schema.getItems(), visitor);
        }
        if (schema.getProperties() != null) {
            for (Object child : schema.getProperties().values()) {
                visitSchema((Schema<?>) child, visitor);
            }
        }
        Object additional = schema.getAdditionalProperties();
        if (additional instanceof Schema<?> additionalSchema) {
            visitSchema(additionalSchema, visitor);
        }
        if (schema.getAllOf() != null) {
            for (Object branch : schema.getAllOf()) {
                visitSchema((Schema<?>) branch, visitor);
            }
        }
        if (schema.getAnyOf() != null) {
            for (Object branch : schema.getAnyOf()) {
                visitSchema((Schema<?>) branch, visitor);
            }
        }
        if (schema.getOneOf() != null) {
            for (Object branch : schema.getOneOf()) {
                visitSchema((Schema<?>) branch, visitor);
            }
        }
    }

    private record PropertyBinding(Type genericType, boolean javaNullable) {}

    private static PropertyBinding resolveProperty(Class<?> modelClass, String propName) {
        for (Class<?> current = modelClass; current != null; current = current.getSuperclass()) {
            for (Field field : current.getDeclaredFields()) {
                if (java.lang.reflect.Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                if (propertyNameMatches(field.getName(), field.getAnnotation(JsonProperty.class), propName)) {
                    return new PropertyBinding(field.getGenericType(), field.isAnnotationPresent(Nullable.class));
                }
            }
            for (Method method : current.getDeclaredMethods()) {
                if (method.getParameterCount() != 0 || method.getReturnType() == void.class) {
                    continue;
                }
                String methodProperty = getterPropertyName(method);
                if (methodProperty != null
                        && propertyNameMatches(methodProperty, method.getAnnotation(JsonProperty.class), propName)) {
                    return new PropertyBinding(
                            method.getGenericReturnType(), method.isAnnotationPresent(Nullable.class));
                }
            }
        }
        return null;
    }

    private static String getterPropertyName(Method method) {
        String name = method.getName();
        if (name.startsWith("get") && name.length() > 3) {
            return decapitalize(name.substring(3));
        }
        if (name.startsWith("is") && name.length() > 2 && method.getReturnType() == boolean.class) {
            return decapitalize(name.substring(2));
        }
        return null;
    }

    private static String decapitalize(String name) {
        if (name.isEmpty()) {
            return name;
        }
        if (name.length() > 1 && Character.isUpperCase(name.charAt(1))) {
            return name;
        }
        return Character.toLowerCase(name.charAt(0)) + name.substring(1);
    }

    private static boolean propertyNameMatches(String javaName, JsonProperty jsonProperty, String openApiName) {
        if (openApiName.equals(javaName)) {
            return true;
        }
        return jsonProperty != null && openApiName.equals(jsonProperty.value());
    }

    static boolean isJsonNullableType(Type type) {
        if (type instanceof Class<?> clazz) {
            return clazz == JsonNullable.class;
        }
        if (type instanceof ParameterizedType parameterizedType) {
            return parameterizedType.getRawType() == JsonNullable.class;
        }
        return false;
    }

    static Class<?> unwrappedRawType(Type type) {
        if (type instanceof ParameterizedType parameterizedType) {
            if (parameterizedType.getRawType() == JsonNullable.class) {
                Type arg = parameterizedType.getActualTypeArguments()[0];
                return rawClass(arg);
            }
            return rawClass(parameterizedType);
        }
        if (type instanceof Class<?> clazz) {
            return clazz;
        }
        return Object.class;
    }

    private static Class<?> rawClass(Type type) {
        if (type instanceof Class<?> clazz) {
            return clazz;
        }
        if (type instanceof ParameterizedType parameterizedType) {
            return (Class<?>) parameterizedType.getRawType();
        }
        return Object.class;
    }

    static void stripOptionalNullability(Schema<?> schema) {
        schema.setNullable(null);
        Set<String> types = schema.getTypes();
        if (types != null && types.contains("null")) {
            Set<String> withoutNull = new LinkedHashSet<>(types);
            withoutNull.remove("null");
            if (withoutNull.size() == 1) {
                schema.setTypes(Set.of(withoutNull.iterator().next()));
            } else if (!withoutNull.isEmpty()) {
                schema.setTypes(withoutNull);
            }
        }
        unwrapNullableAnyOf(schema);
    }

    private static void unwrapNullableAnyOf(Schema<?> schema) {
        if (schema.getAnyOf() == null || schema.getAnyOf().size() != 2) {
            return;
        }
        Schema<?> nonNullBranch = null;
        for (Schema<?> branch : schema.getAnyOf()) {
            if (isNullSchema(branch)) {
                continue;
            }
            if (nonNullBranch != null) {
                return;
            }
            nonNullBranch = branch;
        }
        if (nonNullBranch == null) {
            return;
        }
        mergeSchemaShallow(schema, nonNullBranch);
        schema.setAnyOf(null);
        schema.setOneOf(null);
    }

    static boolean isTwoBranchNullableAnyOf(Schema<?> schema) {
        if (schema.getAnyOf() == null || schema.getAnyOf().size() != 2) {
            return false;
        }
        boolean hasNull = false;
        boolean hasOther = false;
        for (Schema<?> branch : schema.getAnyOf()) {
            if (isNullSchema(branch)) {
                hasNull = true;
            } else {
                hasOther = true;
            }
        }
        return hasNull && hasOther;
    }

    static void convertAnyOfToOneOf(Schema<?> schema) {
        if (schema.getAnyOf() != null && !schema.getAnyOf().isEmpty()) {
            schema.setOneOf(new ArrayList<>(schema.getAnyOf()));
            schema.setAnyOf(null);
        }
    }

    static boolean isStringObjectMap(Type type) {
        if (type instanceof ParameterizedType parameterizedType && parameterizedType.getRawType() == Map.class) {
            Type[] args = parameterizedType.getActualTypeArguments();
            return args.length == 2 && args[0] == String.class && args[1] == Object.class;
        }
        return false;
    }

    static void alignProseMirrorDocRef(Schema<?> schema) {
        schema.set$ref("#/components/schemas/ProseMirrorDoc");
        schema.setType(null);
        schema.setTypes(null);
        schema.setAdditionalProperties(null);
        schema.setAnyOf(null);
        schema.setOneOf(null);
        schema.setProperties(null);
        schema.setRequired(null);
    }

    static void alignFreeFormObject(Schema<?> schema, boolean jsonNullable) {
        if (jsonNullable) {
            schema.setTypes(new LinkedHashSet<>(List.of("object", "null")));
        } else {
            schema.setTypes(Set.of("object"));
        }
        schema.setType(null);
        schema.setAnyOf(null);
        if (!jsonNullable) {
            schema.setNullable(null);
        }
    }

    /** OpenAPI {@code type: null} placeholders are generated as non-{@link Nullable} {@link Object} fields. */
    static void alignPlaceholderObject(Schema<?> schema) {
        schema.setTypes(Set.of("null"));
        schema.setType(null);
        schema.setAnyOf(null);
        schema.setAdditionalProperties(null);
        schema.setNullable(null);
    }

    static void clearInt32Format(Schema<?> schema) {
        if (schema == null) {
            return;
        }
        if (isIntegerSchema(schema) && "int32".equals(schema.getFormat())) {
            schema.setFormat(null);
        }
    }

    static void clearDefaultMaxLength(Schema<?> schema) {
        if (schema == null) {
            return;
        }
        if (Integer.valueOf(Integer.MAX_VALUE).equals(schema.getMaxLength())) {
            schema.setMaxLength(null);
        }
    }

    private static boolean isIntegerSchema(Schema<?> schema) {
        if ("integer".equals(schema.getType())) {
            return true;
        }
        Set<String> types = schema.getTypes();
        return types != null && types.contains("integer");
    }

    private static boolean isNullSchema(Schema<?> schema) {
        if (schema == null) {
            return false;
        }
        if ("null".equals(schema.getType())) {
            return true;
        }
        Set<String> types = schema.getTypes();
        return types != null && types.size() == 1 && types.contains("null");
    }

    private static void mergeSchemaShallow(Schema<?> target, Schema<?> source) {
        if (source.get$ref() != null) {
            target.set$ref(source.get$ref());
            target.setType(null);
            target.setTypes(null);
            target.setAnyOf(null);
            target.setOneOf(null);
            return;
        }
        target.setType(source.getType());
        if (source.getTypes() != null) {
            target.setTypes(new LinkedHashSet<>(source.getTypes()));
        } else {
            target.setTypes(null);
        }
        target.setFormat(source.getFormat());
        target.setDescription(source.getDescription());
        target.setItems(source.getItems());
        target.setProperties(source.getProperties());
        target.setRequired(source.getRequired());
        target.setMinimum(source.getMinimum());
        target.setMaximum(source.getMaximum());
        target.setMinLength(source.getMinLength());
        target.setMaxLength(source.getMaxLength());
        target.setPattern(source.getPattern());
        target.setDefault(source.getDefault());
        target.setAdditionalProperties(source.getAdditionalProperties());
    }
}