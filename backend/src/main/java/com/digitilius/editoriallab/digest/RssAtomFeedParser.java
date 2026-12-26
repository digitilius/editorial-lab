// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.digest;

import org.springframework.lang.Nullable;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Parses RSS 2.0 and Atom 1.0 syndication documents. */
public class RssAtomFeedParser {

    static final int MAX_ITEMS_PER_SOURCE = 50;

    public List<RawFeedItem> parse(byte[] body, URI baseUri) throws Exception {
        Document document = SecureXmlParserFactory.newDocumentBuilder()
                .parse(new ByteArrayInputStream(body));
        Element root = document.getDocumentElement();
        if (root == null) {
            return List.of();
        }
        String local = localName(root);
        List<RawFeedItem> items =
                switch (local) {
                    case "rss" -> parseRss(root, baseUri);
                    case "feed" -> parseAtom(root, baseUri);
                    default -> List.of();
                };
        return capNewest(items, MAX_ITEMS_PER_SOURCE);
    }

    private static List<RawFeedItem> parseRss(Element rssRoot, URI baseUri) {
        Element channel = firstChildElement(rssRoot, "channel");
        if (channel == null) {
            return List.of();
        }
        List<RawFeedItem> items = new ArrayList<>();
        for (Element item : childElements(channel, "item")) {
            String title = textOfChild(item, "title");
            String link = textOfChild(item, "link");
            Element guid = firstChildElement(item, "guid");
            if ((link == null || link.isBlank()) && guid != null) {
                String isPermaLink = guid.getAttribute("isPermaLink");
                if (!"false".equalsIgnoreCase(isPermaLink)) {
                    String guidText = guid.getTextContent();
                    if (guidText != null && guidText.startsWith("http")) {
                        link = guidText.strip();
                    }
                }
            }
            String resolved = resolveItemUrl(link, baseUri);
            if (resolved == null) {
                continue;
            }
            OffsetDateTime published = DigestFeedDates.parseRssPubDate(textOfChild(item, "pubDate"));
            String snippet =
                    DigestSnippetSupport.htmlToPlain(firstNonBlank(textOfChild(item, "description"), textOfChild(item, "encoded")));
            items.add(new RawFeedItem(title, resolved, published, snippet));
        }
        return items;
    }

    private static List<RawFeedItem> parseAtom(Element feedRoot, URI baseUri) {
        List<RawFeedItem> items = new ArrayList<>();
        for (Element entry : childElements(feedRoot, "entry")) {
            String title = textOfChild(entry, "title");
            String link = atomAlternateLink(entry);
            if (link == null) {
                String id = textOfChild(entry, "id");
                if (id != null && id.startsWith("http")) {
                    link = id.strip();
                }
            }
            String resolved = resolveItemUrl(link, baseUri);
            if (resolved == null) {
                continue;
            }
            OffsetDateTime published = firstAtomDate(entry);
            String snippet = DigestSnippetSupport.htmlToPlain(
                    firstNonBlank(textOfChild(entry, "summary"), textOfChild(entry, "content")));
            items.add(new RawFeedItem(title, resolved, published, snippet));
        }
        return items;
    }

    @Nullable
    private static OffsetDateTime firstAtomDate(Element entry) {
        OffsetDateTime published = DigestFeedDates.parseAtomDate(textOfChild(entry, "published"));
        if (published != null) {
            return published;
        }
        return DigestFeedDates.parseAtomDate(textOfChild(entry, "updated"));
    }

    @Nullable
    private static String atomAlternateLink(Element entry) {
        NodeList links = entry.getElementsByTagNameNS("http://www.w3.org/2005/Atom", "link");
        if (links.getLength() == 0) {
            links = entry.getElementsByTagName("link");
        }
        for (int i = 0; i < links.getLength(); i++) {
            if (!(links.item(i) instanceof Element element)) {
                continue;
            }
            String rel = element.getAttribute("rel");
            if (rel.isBlank() || "alternate".equals(rel)) {
                String href = element.getAttribute("href");
                if (href != null && !href.isBlank()) {
                    return href.strip();
                }
            }
        }
        return null;
    }

    static List<RawFeedItem> capNewest(List<RawFeedItem> items, int max) {
        if (items.size() <= max) {
            return items;
        }
        List<RawFeedItem> dated = new ArrayList<>();
        List<RawFeedItem> undated = new ArrayList<>();
        for (RawFeedItem item : items) {
            if (item.publishedAt() != null) {
                dated.add(item);
            } else {
                undated.add(item);
            }
        }
        dated.sort(Comparator.comparing(RawFeedItem::publishedAt).reversed());
        List<RawFeedItem> result = new ArrayList<>(max);
        for (RawFeedItem item : dated) {
            if (result.size() >= max) {
                return result;
            }
            result.add(item);
        }
        for (RawFeedItem item : undated) {
            if (result.size() >= max) {
                return result;
            }
            result.add(item);
        }
        return result;
    }

    @Nullable
    private static String resolveItemUrl(@Nullable String href, URI baseUri) {
        if (href == null || href.isBlank()) {
            return null;
        }
        try {
            URI resolved = baseUri.resolve(href.strip());
            if (!"http".equalsIgnoreCase(resolved.getScheme()) && !"https".equalsIgnoreCase(resolved.getScheme())) {
                return null;
            }
            return resolved.toString();
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    @Nullable
    private static Element firstChildElement(Element parent, String name) {
        for (Element child : childElements(parent, name)) {
            return child;
        }
        return null;
    }

    private static List<Element> childElements(Element parent, String name) {
        List<Element> elements = new ArrayList<>();
        NodeList nodes = parent.getChildNodes();
        for (int i = 0; i < nodes.getLength(); i++) {
            Node node = nodes.item(i);
            if (node instanceof Element element && localName(element).equals(name)) {
                elements.add(element);
            }
        }
        return elements;
    }

    @Nullable
    private static String textOfChild(Element parent, String name) {
        Element child = firstChildElement(parent, name);
        if (child == null) {
            return null;
        }
        String text = child.getTextContent();
        return text == null ? null : text.strip();
    }

  @Nullable
    private static String firstNonBlank(@Nullable String first, @Nullable String second) {
        if (first != null && !first.isBlank()) {
            return first;
        }
        if (second != null && !second.isBlank()) {
            return second;
        }
        return null;
    }

    private static String localName(Element element) {
        String local = element.getLocalName();
        if (local != null && !local.isBlank()) {
            return local;
        }
        String tag = element.getTagName();
        int colon = tag.indexOf(':');
        return colon >= 0 ? tag.substring(colon + 1) : tag;
    }
}