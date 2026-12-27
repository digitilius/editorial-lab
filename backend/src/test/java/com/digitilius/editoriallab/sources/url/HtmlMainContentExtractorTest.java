// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.sources.url;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class HtmlMainContentExtractorTest {

    private final HtmlMainContentExtractor extractor = new HtmlMainContentExtractor();

    @Test
    void stripsBoilerplateTagsAndKeepsArticleText() {
        String html =
                """
                <html><head><title>Page title</title></head><body>
                <nav>Skip me</nav>
                <header>Header</header>
                <svg><text>Icon</text></svg>
                <template>tmpl</template>
                <iframe src="x"></iframe>
                <form><button>Go</button></form>
                <article><p>Main article paragraph.</p></article>
                <footer>Footer</footer>
                <aside>Aside</aside>
                <script>alert(1)</script>
                <style>.x{}</style>
                <noscript>no js</noscript>
                </body></html>
                """;
        HtmlMainContentExtractor.Extracted extracted =
                extractor.extract(html.getBytes(StandardCharsets.UTF_8), "text/html; charset=utf-8", "https://example.com");

        assertThat(extracted.text()).isEqualTo("Main article paragraph.");
        assertThat(extracted.pageTitle()).isEqualTo("Page title");
        assertThat(extracted.text()).doesNotContain("Skip me");
        assertThat(extracted.text()).doesNotContain("Footer");
        assertThat(extracted.text()).doesNotContain("Aside");
    }
}