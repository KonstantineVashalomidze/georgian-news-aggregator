package com.github.konstantinevashalomidze.kostanews.service;

import com.github.konstantinevashalomidze.kostanews.model.NewsArticle;
import com.github.konstantinevashalomidze.kostanews.service.sources.NewsSource;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.Collectors;

@Service
public class NewsAggregatorService {

    private static final Logger logger = LoggerFactory.getLogger(NewsAggregatorService.class);
    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("MMM dd, yyyy HH:mm");

    @Autowired
    private List<NewsSource> newsSources;

    // Caffeine cache for per-source articles with automatic expiration
    private Cache<String, SourceCacheEntry> sourceCache;

    // Scheduled executor for per-source refresh tasks
    private final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(4);

    // Track scheduled tasks for each source
    private final Map<String, ScheduledFuture<?>> scheduledTasks = new ConcurrentHashMap<>();

    @PostConstruct
    public void init() {
        try {
            // Initialize Caffeine cache with memory optimization
            sourceCache = Caffeine.newBuilder()
                    .maximumSize(10_000)
                    .expireAfterWrite(24, TimeUnit.HOURS)
                    .recordStats()
                    .build();

            // Schedule initial fetch and recurring fetches for each source
            if (newsSources != null && !newsSources.isEmpty()) {
                for (NewsSource source : newsSources) {
                    if (source == null) {
                        logger.warn("Null news source found, skipping");
                        continue;
                    }

                    if (!source.isEnabled()) {
                        logger.debug("Skipping disabled source: {}", source.getSourceName());
                        continue;
                    }

                    scheduleSourceRefresh(source);
                }

                logger.info("Initialized NewsAggregatorService with {} enabled sources",
                        scheduledTasks.size());
            } else {
                logger.warn("No news sources configured!");
            }
        } catch (Exception e) {
            logger.error("Error initializing NewsAggregatorService", e);
        }
    }

    @PreDestroy
    public void shutdown() {
        logger.info("Shutting down NewsAggregatorService");

        // Cancel all scheduled tasks
        for (ScheduledFuture<?> task : scheduledTasks.values()) {
            if (task != null) {
                task.cancel(false);
            }
        }

        // Shutdown executor
        scheduler.shutdown();
        try {
            if (!scheduler.awaitTermination(5, TimeUnit.SECONDS)) {
                scheduler.shutdownNow();
            }
        } catch (InterruptedException e) {
            scheduler.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Schedule periodic refresh for a specific source based on its reload interval
     */
    private void scheduleSourceRefresh(NewsSource source) {
        try {
            String sourceName = source.getSourceName();
            int intervalMinutes = source.reloadIntervalMinutes();

            // Validate interval
            if (intervalMinutes <= 0) {
                logger.warn("Invalid refresh interval for {}: {} minutes, using default 30",
                        sourceName, intervalMinutes);
                intervalMinutes = 30;
            }

            // Initial fetch with small delay to stagger requests
            scheduler.schedule(
                    () -> fetchAndCacheSource(source),
                    5,
                    TimeUnit.SECONDS
            );

            // Schedule recurring fetch
            ScheduledFuture<?> task = scheduler.scheduleAtFixedRate(
                    () -> fetchAndCacheSource(source),
                    intervalMinutes,
                    intervalMinutes,
                    TimeUnit.MINUTES
            );

            scheduledTasks.put(sourceName, task);
            logger.info("Scheduled {} to refresh every {} minutes", sourceName, intervalMinutes);
        } catch (Exception e) {
            logger.error("Error scheduling source refresh for {}", source.getSourceName(), e);
        }
    }

    /**
     * Fetch articles from a source and update cache
     */
    private void fetchAndCacheSource(NewsSource source) {
        String sourceName = "unknown";
        try {
            sourceName = source.getSourceName();
            logger.info("Fetching from: {}", sourceName);

            List<NewsArticle> articles = source.fetchArticles();

            if (articles == null) {
                logger.warn("Source {} returned null articles list", sourceName);
                articles = new ArrayList<>();
            }

            SourceCacheEntry entry = new SourceCacheEntry(
                    articles,
                    LocalDateTime.now(),
                    source.reloadIntervalMinutes()
            );

            sourceCache.put(sourceName, entry);
            logger.info("Cached {} articles from {} at {}",
                    articles.size(), sourceName, entry.lastFetchTime().format(FORMATTER));
        } catch (Exception e) {
            logger.error("Error fetching from {}: {}", sourceName, e.getMessage(), e);
        }
    }

    /**
     * Get all articles from all sources (aggregated view)
     */
    public List<NewsArticle> getAllArticles() {
        List<NewsArticle> allArticles = new ArrayList<>();

        try {
            Map<String, SourceCacheEntry> allEntries = sourceCache.asMap();

            if (allEntries.isEmpty()) {
                logger.debug("Cache is empty, no articles available");
                return allArticles;
            }

            for (SourceCacheEntry entry : allEntries.values()) {
                if (entry != null && entry.articles() != null) {
                    allArticles.addAll(entry.articles());
                }
            }

            // Sort by published date (newest first)
            allArticles.sort((a1, a2) -> {
                LocalDateTime d1 = a1.getPublishedAt();
                LocalDateTime d2 = a2.getPublishedAt();
                if (d1 == null && d2 == null) return 0;
                if (d1 == null) return 1;
                if (d2 == null) return -1;
                return d2.compareTo(d1);
            });

            logger.debug("Serving {} aggregated articles from cache", allArticles.size());
        } catch (Exception e) {
            logger.error("Error getting all articles", e);
        }

        return allArticles;
    }

    /**
     * Get article by URL
     */
    public Optional<NewsArticle> getArticleByUrl(String url) {
        if (url == null || url.trim().isEmpty()) {
            return Optional.empty();
        }

        try {
            return getAllArticles().stream()
                    .filter(article -> article.getUrl() != null && article.getUrl().equals(url))
                    .findFirst();
        } catch (Exception e) {
            logger.error("Error finding article by URL: {}", url, e);
            return Optional.empty();
        }
    }

    /**
     * Get articles by source name
     */
    public List<NewsArticle> getArticlesBySource(String sourceName) {
        if (sourceName == null || sourceName.trim().isEmpty()) {
            return new ArrayList<>();
        }

        logger.debug("Fetching articles from source: {}", sourceName);

        try {
            SourceCacheEntry entry = sourceCache.getIfPresent(sourceName);
            if (entry != null && entry.articles() != null) {
                return new ArrayList<>(entry.articles());
            }
        } catch (Exception e) {
            logger.error("Error getting articles by source: {}", sourceName, e);
        }

        return new ArrayList<>();
    }

    /**
     * Get articles by category
     */
    public List<NewsArticle> getArticlesByCategory(String category) {
        if (category == null || category.trim().isEmpty()) {
            return new ArrayList<>();
        }

        logger.debug("Fetching articles for category: {}", category);

        try {
            return getAllArticles().stream()
                    .filter(article -> article.getCategory() != null &&
                            article.getCategory().equalsIgnoreCase(category))
                    .collect(Collectors.toList());
        } catch (Exception e) {
            logger.error("Error getting articles by category: {}", category, e);
            return new ArrayList<>();
        }
    }

    /**
     * Search articles by keyword in title, description, or content
     */
    public List<NewsArticle> searchArticles(String keyword) {
        if (keyword == null || keyword.trim().isEmpty()) {
            return new ArrayList<>();
        }

        logger.debug("Searching articles with keyword: {}", keyword);

        try {
            String lowerKeyword = keyword.toLowerCase();

            return getAllArticles().stream()
                    .filter(article ->
                            (article.getTitle() != null &&
                                    article.getTitle().toLowerCase().contains(lowerKeyword)) ||
                                    (article.getDescription() != null &&
                                            article.getDescription().toLowerCase().contains(lowerKeyword)) ||
                                    (article.getContent() != null &&
                                            article.getContent().toLowerCase().contains(lowerKeyword))
                    )
                    .collect(Collectors.toList());
        } catch (Exception e) {
            logger.error("Error searching articles with keyword: {}", keyword, e);
            return new ArrayList<>();
        }
    }

    /**
     * Get all available source names
     */
    public List<String> getAllSources() {
        try {
            if (newsSources == null || newsSources.isEmpty()) {
                return new ArrayList<>();
            }

            return newsSources.stream()
                    .filter(Objects::nonNull)
                    .filter(NewsSource::isEnabled)
                    .map(NewsSource::getSourceName)
                    .filter(Objects::nonNull)
                    .distinct()
                    .sorted()
                    .collect(Collectors.toList());
        } catch (Exception e) {
            logger.error("Error getting all sources", e);
            return new ArrayList<>();
        }
    }

    /**
     * Get all unique categories from cached articles
     */
    public List<String> getAllCategories() {
        try {
            return getAllArticles().stream()
                    .map(NewsArticle::getCategory)
                    .filter(Objects::nonNull)
                    .filter(category -> !category.trim().isEmpty())
                    .distinct()
                    .sorted()
                    .collect(Collectors.toList());
        } catch (Exception e) {
            logger.error("Error getting all categories", e);
            return new ArrayList<>();
        }
    }

    /**
     * Get cache status information as formatted string for display
     */
    public String getCacheStatus() {
        try {
            Map<String, SourceCacheEntry> allEntries = sourceCache.asMap();
            int totalArticles = getAllArticles().size();

            return String.format("Total: %d articles from %d sources. Last updated: %s",
                    totalArticles,
                    allEntries.size(),
                    LocalDateTime.now().format(FORMATTER));
        } catch (Exception e) {
            logger.error("Error getting cache status", e);
            return "Cache status unavailable";
        }
    }

    /**
     * Get detailed cache status information
     */
    public Map<String, Object> getCacheStatusDetailed() {
        Map<String, Object> status = new LinkedHashMap<>();

        try {
            Map<String, SourceCacheEntry> allEntries = sourceCache.asMap();

            status.put("totalArticles", getAllArticles().size());
            status.put("cachedSources", allEntries.size());
            status.put("cacheStats", sourceCache.stats().toString());

            Map<String, String> sourceDetails = new LinkedHashMap<>();
            for (var entry : allEntries.entrySet()) {
                SourceCacheEntry cacheEntry = entry.getValue();
                if (cacheEntry != null) {
                    sourceDetails.put(entry.getKey(), String.format(
                            "Articles: %d, Last fetch: %s, Interval: %d min",
                            cacheEntry.articles() != null ? cacheEntry.articles().size() : 0,
                            cacheEntry.lastFetchTime() != null ?
                                    cacheEntry.lastFetchTime().format(FORMATTER) : "unknown",
                            cacheEntry.reloadIntervalMinutes()
                    ));
                }
            }
            status.put("sources", sourceDetails);
        } catch (Exception e) {
            logger.error("Error getting detailed cache status", e);
            status.put("error", e.getMessage());
        }

        return status;
    }

    /**
     * Internal class to hold cached source data with metadata
     */
    private record SourceCacheEntry(
            List<NewsArticle> articles,
            LocalDateTime lastFetchTime,
            int reloadIntervalMinutes) {

        private SourceCacheEntry(List<NewsArticle> articles,
                                 LocalDateTime lastFetchTime,
                                 int reloadIntervalMinutes) {
            this.articles = articles != null ? List.copyOf(articles) : List.of();
            this.lastFetchTime = lastFetchTime != null ? lastFetchTime : LocalDateTime.now();
            this.reloadIntervalMinutes = reloadIntervalMinutes > 0 ? reloadIntervalMinutes : 30;
        }
    }
}