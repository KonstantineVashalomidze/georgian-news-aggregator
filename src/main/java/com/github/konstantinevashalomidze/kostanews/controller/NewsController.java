package com.github.konstantinevashalomidze.kostanews.controller;

import com.github.konstantinevashalomidze.kostanews.model.NewsArticle;
import com.github.konstantinevashalomidze.kostanews.service.NewsAggregatorService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

@Controller
@CrossOrigin(origins = "*")
public class NewsController {

    private static final Logger logger = LoggerFactory.getLogger(NewsController.class);

    @Autowired
    private NewsAggregatorService aggregatorService;

    private static final DateTimeFormatter DATE_FORMATTER =
            DateTimeFormatter.ofPattern("MMM dd, yyyy HH:mm");
    /**
     * Home page - Simple smart feed without filters
     */
    @GetMapping("/")
    public String home(Model model) {
        try {
            List<NewsArticle> articles = aggregatorService.getAllArticles();
            logger.info("Total articles from service: {}", articles.size());

            // Add attributes to model
            model.addAttribute("articles", articles);
            model.addAttribute("totalArticles", articles.size());

        } catch (Exception e) {
            logger.error("Error in home controller", e);
            model.addAttribute("articles", new ArrayList<>());
            model.addAttribute("totalArticles", 0);
            model.addAttribute("error", "Unable to load articles. Please try again later.");
        }

        return "index";
    }

    /**
     * Article detail page
     */
    @GetMapping("/article")
    public String articleDetail(@RequestParam String url, Model model) {
        try {
            if (url == null || url.trim().isEmpty()) {
                return "redirect:/";
            }

            Optional<NewsArticle> article = aggregatorService.getArticleByUrl(url);

            if (article.isEmpty()) {
                logger.warn("Article not found: {}", url);
                return "redirect:/";
            }

            NewsArticle current = article.get();

            // Get related articles
            List<NewsArticle> allArticles = aggregatorService.getAllArticles();

            int randomIndex = (int) (Math.random() * (allArticles.size() - 1)+ 5);
            List<NewsArticle> related = allArticles.subList(randomIndex - 5, randomIndex);

            model.addAttribute("article", current);
            model.addAttribute("relatedArticles", related);

        } catch (Exception e) {
            logger.error("Error in article detail controller", e);
            return "redirect:/";
        }

        return "article";
    }


}