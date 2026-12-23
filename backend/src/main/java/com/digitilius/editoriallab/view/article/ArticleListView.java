// Copyright 2026 Stanislav Makarov and contributors
// SPDX-License-Identifier: AGPL-3.0-only

package com.digitilius.editoriallab.view.article;

import com.digitilius.editoriallab.entity.Article;
import com.digitilius.editoriallab.view.main.MainView;
import com.vaadin.flow.router.Route;
import io.jmix.flowui.view.LookupComponent;
import io.jmix.flowui.view.StandardListView;
import io.jmix.flowui.view.ViewController;
import io.jmix.flowui.view.ViewDescriptor;

@Route(value = "articles-admin", layout = MainView.class)
@ViewController(id = "editlab_Article.list")
@ViewDescriptor(path = "article-list-view.xml")
@LookupComponent("articlesDataGrid")
public class ArticleListView extends StandardListView<Article> {
}
