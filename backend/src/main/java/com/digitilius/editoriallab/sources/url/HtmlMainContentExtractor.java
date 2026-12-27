// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.sources.url;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.jsoup.select.NodeTraversor;
import org.jsoup.select.NodeVisitor;
import org.springframework.lang.Nullable;

import java.io.ByteArrayInputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Extracts main text and page title from HTML using jsoup.
 */
public class HtmlMainContentExtractor {

    public record Extracted(String text, @Nullable String pageTitle) {}

    public Extracted extract(byte[] body, @Nullable String contentTypeHeader, String baseUri) {
        String charsetName = charsetNameForHtml(contentTypeHeader);
        Document document;
        try {
            document = Jsoup.parse(new ByteArrayInputStream(body), charsetName, baseUri);
        } catch (java.io.IOException exception) {
            return new Extracted("", null);
        }
        document.select(
                        "script, style, nav, header, footer, aside, noscript, svg, template, iframe, form, button")
                .remove();
        Element root = document.selectFirst("article");
        if (root == null) {
            root = document.selectFirst("main");
        }
        if (root == null) {
            root = document.body();
        }
        String text = root != null ? extractBlockText(root) : "";
        String pageTitle = document.title();
        if (pageTitle == null || pageTitle.isBlank()) {
            Element og = document.selectFirst("meta[property=og:title]");
            if (og != null) {
                pageTitle = og.attr("content");
            }
        }
        if (pageTitle != null) {
            pageTitle = pageTitle.strip();
            if (pageTitle.isEmpty()) {
                pageTitle = null;
            }
        }
        return new Extracted(text.strip(), pageTitle);
    }

    @Nullable
    private static String charsetNameForHtml(@Nullable String contentTypeHeader) {
        if (contentTypeHeader == null || !contentTypeHeader.toLowerCase(Locale.ROOT).contains("charset=")) {
            return null;
        }
        return UrlPlainTextDecoder.charsetFromHeader(contentTypeHeader).name();
    }

    private static String extractBlockText(Element root) {
        List<String> blocks = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        NodeVisitor visitor = new NodeVisitor() {
            @Override
            public void head(Node node, int depth) {
                if (node instanceof TextNode textNode) {
                    appendCollapsed(current, textNode.text());
                } else if (node instanceof Element element) {
                    String tag = element.normalName();
                    if (tag.equals("br")) {
                        current.append('\n');
                    } else if (isBlock(tag)) {
                        flushBlock();
                    }
                }
            }

            @Override
            public void tail(Node node, int depth) {
                if (node instanceof Element element && isBlock(element.normalName())) {
                    flushBlock();
                }
            }

            private void flushBlock() {
                String block = current.toString().strip();
                current.setLength(0);
                if (!block.isEmpty()) {
                    blocks.add(block);
                }
            }

            private void appendCollapsed(StringBuilder target, String text) {
                if (text.isEmpty()) {
                    return;
                }
                String normalized = text.replaceAll("[\\t\\f\\r ]+", " ");
                if (normalized.isBlank()) {
                    return;
                }
                if (!target.isEmpty() && !Character.isWhitespace(target.charAt(target.length() - 1))) {
                    target.append(' ');
                }
                target.append(normalized.strip());
            }
        };
        NodeTraversor.traverse(visitor, root);
        if (!current.isEmpty()) {
            String block = current.toString().strip();
            if (!block.isEmpty()) {
                blocks.add(block);
            }
        }
        return String.join("\n\n", blocks);
    }

    private static boolean isBlock(String tag) {
        return tag.equals("p")
                || tag.equals("li")
                || tag.equals("h1")
                || tag.equals("h2")
                || tag.equals("h3")
                || tag.equals("h4")
                || tag.equals("h5")
                || tag.equals("h6")
                || tag.equals("div")
                || tag.equals("section")
                || tag.equals("article")
                || tag.equals("blockquote");
    }
}
