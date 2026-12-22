// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.outline;

import com.digitilius.editoriallab.api.generated.model.Outline;
import com.digitilius.editoriallab.api.generated.model.OutlineItem;
import com.digitilius.editoriallab.service.OutlineState;
import com.digitilius.editoriallab.service.OutlineState.StoredOutlineItem;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.lang.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Parses and serializes persisted outline JSON and validates API / agent payloads.
 */
@Component("editlab_OutlineCodec")
public final class OutlineCodec {

    private static final Logger log = LoggerFactory.getLogger(OutlineCodec.class);

    static final int MAX_DEPTH = 5;
    static final int MAX_NODES = 200;
    static final int MAX_FIELD_LENGTH = 8_000;
    static final int MAX_JSON_LENGTH = 512_000;
    static final int MAX_ITEM_ID_LENGTH = 128;

    private static final String ID_PREFIX = "o_";
    private static final int ID_SUFFIX_LENGTH = 10;
    private static final char[] ID_ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyz".toCharArray();

    private static final OutlineState EMPTY = new OutlineState(0, null, null, List.of());

    private final ObjectMapper objectMapper;
    private final SecureRandom random;

    public OutlineCodec(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        this.random = new SecureRandom();
    }

    public OutlineState parse(@Nullable String json) {
        if (json == null || json.isBlank()) {
            return EMPTY;
        }
        try {
            JsonNode root = objectMapper.readTree(json);
            if (!root.isObject()) {
                log.warn("Corrupt article outline JSON: root is not an object");
                return EMPTY;
            }
            int revision = root.path("revision").isNumber() ? root.path("revision").asInt() : 0;
            if (revision < 0) {
                revision = 0;
            }
            String thesis = nullableText(root.get("thesis"));
            String angle = nullableText(root.get("angle"));
            List<StoredOutlineItem> items = parseStoredItems(root.get("items"));
            return new OutlineState(revision, thesis, angle, items);
        } catch (Exception exception) {
            log.warn("Corrupt article outline JSON: {}", exception.getMessage());
            return EMPTY;
        }
    }

    public String serialize(OutlineState state) {
        ObjectNode root = objectMapper.createObjectNode();
        root.put("revision", state.revision());
        if (state.thesis() != null) {
            root.put("thesis", state.thesis());
        }
        if (state.angle() != null) {
            root.put("angle", state.angle());
        }
        ArrayNode items = root.putArray("items");
        for (StoredOutlineItem item : state.items()) {
            items.add(serializeItem(item));
        }
        try {
            return objectMapper.writeValueAsString(root);
        } catch (Exception exception) {
            throw new IllegalStateException("Failed to serialize outline", exception);
        }
    }

    public List<StoredOutlineItem> fromApi(Outline api) {
        if (api.getItems() == null) {
            throw new IllegalArgumentException("items is required");
        }
        validateTopLevelFields(api.getThesis(), api.getAngle());
        return fromApiItems(api.getItems(), 1);
    }

    public List<StoredOutlineItem> fromAgentJson(JsonNode root) {
        if (root == null || !root.isObject()) {
            throw new IllegalArgumentException("outline must be an object");
        }
        String thesis = nullableText(root.get("thesis"));
        String angle = nullableText(root.get("angle"));
        validateTopLevelFields(thesis, angle);
        JsonNode itemsNode = root.get("items");
        if (itemsNode == null || !itemsNode.isArray()) {
            throw new IllegalArgumentException("items is required");
        }
        return fromAgentItems(itemsNode, 1);
    }

    @Nullable
    public String thesisFromAgent(JsonNode root) {
        return root != null && root.isObject() ? nullableText(root.get("thesis")) : null;
    }

    @Nullable
    public String angleFromAgent(JsonNode root) {
        return root != null && root.isObject() ? nullableText(root.get("angle")) : null;
    }

    public void ensureSerializedSize(OutlineState state) {
        String json = serialize(state);
        if (json.length() > MAX_JSON_LENGTH) {
            throw new IllegalArgumentException("outline is too large");
        }
    }

    public void assignIds(List<StoredOutlineItem> items) {
        Set<String> used = collectIds(items);
        mutateAssignIds(items, used);
    }

    public void ensureUniqueIds(List<StoredOutlineItem> items) {
        Set<String> seen = new HashSet<>();
        walkIds(items, id -> {
            if (!seen.add(id)) {
                throw new IllegalArgumentException("duplicate outline item id");
            }
        });
    }

    public Map<String, List<String>> collectSourceRefsById(List<StoredOutlineItem> items) {
        Map<String, List<String>> refs = new HashMap<>();
        dfsRefs(items, refs);
        return refs;
    }

    public void mergeSourceRefs(List<StoredOutlineItem> items, Map<String, List<String>> refsById) {
        mutateMergeRefs(items, refsById);
    }

    public List<StoredOutlineItem> copyItems(List<StoredOutlineItem> items) {
        return copyItemsStatic(items);
    }

    private static List<StoredOutlineItem> copyItemsStatic(List<StoredOutlineItem> items) {
        List<StoredOutlineItem> copy = new ArrayList<>(items.size());
        for (StoredOutlineItem item : items) {
            copy.add(new StoredOutlineItem(
                    item.id(),
                    item.text(),
                    item.sourceRefs() == null ? null : List.copyOf(item.sourceRefs()),
                    copyItemsStatic(item.children())));
        }
        return copy;
    }

    private List<StoredOutlineItem> fromApiItems(List<OutlineItem> apiItems, int depth) {
        if (depth > MAX_DEPTH) {
            throw new IllegalArgumentException("outline tree is too deep");
        }
        List<StoredOutlineItem> result = new ArrayList<>(apiItems.size());
        for (OutlineItem apiItem : apiItems) {
            if (apiItem == null) {
                throw new IllegalArgumentException("outline item must not be null");
            }
            String text = apiItem.getText();
            if (text == null || text.isBlank()) {
                throw new IllegalArgumentException("outline item text is required");
            }
            text = text.strip();
            validateItemText(text);
            String id = normalizeIncomingId(apiItem.getId());
            List<OutlineItem> childrenApi = apiItem.getChildren();
            List<StoredOutlineItem> children = childrenApi == null || childrenApi.isEmpty()
                    ? List.of()
                    : fromApiItems(childrenApi, depth + 1);
            result.add(new StoredOutlineItem(id, text, null, children));
        }
        ensureNodeCount(result);
        return result;
    }

    private List<StoredOutlineItem> fromAgentItems(JsonNode itemsNode, int depth) {
        if (depth > MAX_DEPTH) {
            throw new IllegalArgumentException("outline tree is too deep");
        }
        List<StoredOutlineItem> result = new ArrayList<>();
        for (JsonNode child : itemsNode) {
            if (!child.isObject()) {
                throw new IllegalArgumentException("outline item must be an object");
            }
            String text = requiredItemText(child.get("text"));
            String id = normalizeIncomingId(nullableText(child.get("id")));
            List<String> sourceRefs = parseSourceRefs(child.get("sourceRefs"));
            JsonNode childrenNode = child.get("children");
            List<StoredOutlineItem> children = List.of();
            if (childrenNode != null && childrenNode.isArray() && !childrenNode.isEmpty()) {
                children = fromAgentItems(childrenNode, depth + 1);
            }
            result.add(new StoredOutlineItem(id, text, sourceRefs, children));
        }
        ensureNodeCount(result);
        return result;
    }

    private List<StoredOutlineItem> parseStoredItems(@Nullable JsonNode itemsNode) {
        if (itemsNode == null || !itemsNode.isArray()) {
            return List.of();
        }
        List<StoredOutlineItem> result = new ArrayList<>();
        for (JsonNode child : itemsNode) {
            if (!child.isObject()) {
                continue;
            }
            String text = nullableText(child.get("text"));
            if (text == null) {
                continue;
            }
            String id = nullableText(child.get("id"));
            if (id == null || id.isBlank()) {
                id = null;
            }
            List<String> sourceRefs = parseSourceRefs(child.get("sourceRefs"));
            List<StoredOutlineItem> children = parseStoredItems(child.get("children"));
            result.add(new StoredOutlineItem(
                    id != null ? id : "",
                    text,
                    sourceRefs,
                    children));
        }
        return result;
    }

    private ObjectNode serializeItem(StoredOutlineItem item) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("id", item.id());
        node.put("text", item.text());
        if (item.sourceRefs() != null && !item.sourceRefs().isEmpty()) {
            ArrayNode refs = node.putArray("sourceRefs");
            for (String ref : item.sourceRefs()) {
                refs.add(ref);
            }
        }
        ArrayNode children = node.putArray("children");
        for (StoredOutlineItem child : item.children()) {
            children.add(serializeItem(child));
        }
        return node;
    }

    private void validateTopLevelFields(@Nullable String thesis, @Nullable String angle) {
        if (thesis != null && thesis.length() > MAX_FIELD_LENGTH) {
            throw new IllegalArgumentException("thesis is too long");
        }
        if (angle != null && angle.length() > MAX_FIELD_LENGTH) {
            throw new IllegalArgumentException("angle is too long");
        }
    }

    private static String requiredItemText(@Nullable JsonNode node) {
        String text = nullableText(node);
        if (text == null || text.isBlank()) {
            throw new IllegalArgumentException("outline item text is required");
        }
        text = text.strip();
        validateItemText(text);
        return text;
    }

    private static void validateItemText(String text) {
        if (text.length() > MAX_FIELD_LENGTH) {
            throw new IllegalArgumentException("outline item text is too long");
        }
    }

    @Nullable
    private static String normalizeIncomingId(@Nullable String id) {
        if (id == null || id.isBlank()) {
            return "";
        }
        id = id.strip();
        if (id.length() > MAX_ITEM_ID_LENGTH) {
            throw new IllegalArgumentException("outline item id is too long");
        }
        return id;
    }

    @Nullable
    private static List<String> parseSourceRefs(@Nullable JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        if (!node.isArray()) {
            throw new IllegalArgumentException("sourceRefs must be an array");
        }
        List<String> refs = new ArrayList<>();
        for (JsonNode element : node) {
            if (!element.isString()) {
                throw new IllegalArgumentException("sourceRefs must contain strings");
            }
            refs.add(element.asString());
        }
        return refs.isEmpty() ? null : refs;
    }

    @Nullable
    private static String nullableText(@Nullable JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return null;
        }
        if (!node.isString()) {
            return null;
        }
        String text = node.asString();
        return text.isEmpty() ? null : text;
    }

    private void ensureNodeCount(List<StoredOutlineItem> roots) {
        int[] count = {0};
        walk(roots, item -> {
            count[0]++;
            if (count[0] > MAX_NODES) {
                throw new IllegalArgumentException("outline has too many items");
            }
        });
    }

    private void mutateAssignIds(List<StoredOutlineItem> items, Set<String> used) {
        for (int i = 0; i < items.size(); i++) {
            StoredOutlineItem item = items.get(i);
            String id = item.id();
            if (id == null || id.isBlank()) {
                id = generateId(used);
            }
            used.add(id);
            List<StoredOutlineItem> children = new ArrayList<>(item.children());
            mutateAssignIds(children, used);
            items.set(i, new StoredOutlineItem(id, item.text(), item.sourceRefs(), children));
        }
    }

    private String generateId(Set<String> used) {
        while (true) {
            String candidate = ID_PREFIX + randomSuffix();
            if (!used.contains(candidate)) {
                return candidate;
            }
        }
    }

    private String randomSuffix() {
        char[] chars = new char[ID_SUFFIX_LENGTH];
        for (int i = 0; i < ID_SUFFIX_LENGTH; i++) {
            chars[i] = ID_ALPHABET[random.nextInt(ID_ALPHABET.length)];
        }
        return new String(chars);
    }

    private static Set<String> collectIds(List<StoredOutlineItem> items) {
        Set<String> ids = new HashSet<>();
        walkIds(items, ids::add);
        return ids;
    }

    private static void walkIds(List<StoredOutlineItem> items, java.util.function.Consumer<String> action) {
        walk(items, item -> {
            if (item.id() != null && !item.id().isBlank()) {
                action.accept(item.id());
            }
        });
    }

    private static void dfsRefs(List<StoredOutlineItem> items, Map<String, List<String>> refsById) {
        for (StoredOutlineItem item : items) {
            if (item.id() != null && !item.id().isBlank() && item.sourceRefs() != null) {
                refsById.put(item.id(), item.sourceRefs());
            }
            dfsRefs(item.children(), refsById);
        }
    }

    private void mutateMergeRefs(List<StoredOutlineItem> items, Map<String, List<String>> refsById) {
        for (int i = 0; i < items.size(); i++) {
            StoredOutlineItem item = items.get(i);
            List<String> refs = item.sourceRefs();
            if ((refs == null || refs.isEmpty()) && item.id() != null && !item.id().isBlank()) {
                List<String> stored = refsById.get(item.id());
                if (stored != null) {
                    refs = stored;
                }
            }
            List<StoredOutlineItem> children = new ArrayList<>(item.children());
            mutateMergeRefs(children, refsById);
            items.set(i, new StoredOutlineItem(item.id(), item.text(), refs, children));
        }
    }

    private static void walk(List<StoredOutlineItem> items, java.util.function.Consumer<StoredOutlineItem> action) {
        for (StoredOutlineItem item : items) {
            action.accept(item);
            walk(item.children(), action);
        }
    }
}