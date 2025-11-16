package com.github.konstantinevashalomidze.kostanews.service.sources;

import com.github.konstantinevashalomidze.kostanews.model.NewsArticle;

import java.util.List;

public interface NewsSource {
    String getSourceName();
    int reloadIntervalMinutes();
    List<NewsArticle> fetchArticles();
    boolean isEnabled();
}
