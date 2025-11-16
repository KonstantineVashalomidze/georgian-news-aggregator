package com.github.konstantinevashalomidze.kostanews.service.sources;

import com.github.konstantinevashalomidze.kostanews.model.NewsArticle;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.*;
import java.util.regex.Pattern;

@Component
public class FortunaGeSource extends AbstractNewsSource {

    @Value("${source.fortuna.ge}")
    private boolean enabled;

    private static final String URL = "https://fortuna.ge/";
    private static final Pattern URL_PATTERN =
            Pattern.compile("https?://fortuna\\.ge/([^/]*-[^/]*-[^/]*)/");
    private static final DateTimeFormatter DATE_FORMATTER =
            DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss");

    // Thread pool for parallel article fetching
    private final ExecutorService executorService =
            Executors.newFixedThreadPool(10);

    @Override
    public String getSourceName() {
        return "fortuna";
    }

    @Override
    public int reloadIntervalMinutes() {
        return 20;
    }

    @Override
    public List<NewsArticle> fetchArticles() {
        logger.info("Fetching from Fortuna...");

        // Fetch main page HTML
        String mainPageHtml = restTemplate.getForObject(URL, String.class);

        // Extract article URLs
        Set<String> articleUrls = extractArticleUrls(mainPageHtml);
        logger.info("Found {} article URLs", articleUrls.size());

        // Scrape articles in parallel
        List<CompletableFuture<NewsArticle>> futures = new ArrayList<>();
        for (String articleUrl : articleUrls) {
            if (articleUrl != null) {
                CompletableFuture<NewsArticle> future = CompletableFuture.supplyAsync(
                        () -> {
                            try {
                                return scrapeArticle(articleUrl);
                            } catch (Exception e) {
                                logger.error("Failed to scrape article: " + articleUrl, e);
                                return null;
                            }
                        },
                        executorService
                );
                futures.add(future);
            }
        }

        // Collect results
        List<NewsArticle> articles = new ArrayList<>();
        for (CompletableFuture<NewsArticle> future : futures) {
            try {
                NewsArticle article = future.get(30, TimeUnit.SECONDS);
                if (article != null) {
                    articles.add(article);
                }
            } catch (TimeoutException e) {
                logger.error("Article fetch timed out", e);
                future.cancel(true);
            } catch (Exception e) {
                logger.error("Failed to get article", e);
            }
        }

        logger.info("Fetched {} articles from Fortuna", articles.size());
        return articles;
    }

    private Set<String> extractArticleUrls(String html) {
        Set<String> urls = new HashSet<>();
        Document doc = Jsoup.parse(html);

        Elements links = doc.select("a[href~=https?://fortuna\\.ge/[^/]*-[^/]*-[^/]*/]");

        for (Element link : links) {
            String href = link.attr("href");
            if (!href.endsWith("/")) {
                href += "/";
            }
            urls.add(href);
        }

        return urls;
    }

    private NewsArticle scrapeArticle(String url) {
        String html = restTemplate.getForObject(url, String.class);
        if (html == null) {
            logger.error("Failed to fetch article: " + url);
            return null;
        }
        Document doc = Jsoup.parse(html);

        NewsArticle.NewsArticleBuilder article = NewsArticle.builder();
        article.url(url);
        article.source(getSourceName());

        // Extract title
        Element titleElement = doc.selectFirst("h1");
        if (titleElement != null) {
            article.title(titleElement.text());
        }

        // Extract image
        Element imgElement = doc.selectFirst(".wi-featured-image img");
        if (imgElement != null) {
            article.imageUrl(imgElement.attr("src"));
        }

        // Extract content
        Elements contentParagraphs = doc.select(".wi-post-content p");
        if (!contentParagraphs.isEmpty()) {
            StringBuilder content = new StringBuilder(contentParagraphs.size() * 100);
            for (Element p : contentParagraphs) {
                String text = p.text();
                if (!text.isEmpty()) {
                    content.append(text).append("\n\n");
                }
            }
            article.content(content.toString().trim());

            // Description from first paragraph
            article.description(contentParagraphs.first().text());
        }

        // Extract date
        Element dateElement = doc.selectFirst(".elementor-post-info__item--type-date");
        if (dateElement != null) {
            article.publishedAt(parseDate(dateElement.text()));
        }

        // Extract category
        Element categoryElement = doc.selectFirst(".elementor-post-info__terms-list-item");
        if (categoryElement != null) {
            article.category(categoryElement.text());
        }

        return article.build();
    }

    private LocalDateTime parseDate(String dateStr) {
        try {
            return LocalDateTime.parse(dateStr.trim() + " 00:00:00", DATE_FORMATTER);
        } catch (Exception e) {
            logger.warn("Failed to parse date: " + dateStr);
            return LocalDateTime.now();
        }
    }

    // Cleanup method - call this on application shutdown
    public void shutdown() {
        executorService.shutdown();
        try {
            if (!executorService.awaitTermination(60, TimeUnit.SECONDS)) {
                executorService.shutdownNow();
            }
        } catch (InterruptedException e) {
            executorService.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}