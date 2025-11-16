package com.github.konstantinevashalomidze.kostanews.model;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class NewsArticle {
    private Long id;
    private String title;
    private String description;
    private String content;
    private String url;
    private String imageUrl;
    private String source;
    private String author;
    private LocalDateTime publishedAt;
    private String category;
}