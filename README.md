# Georgian News Aggregator

A Spring Boot app that scrapes Georgian news sites and serves them as a single, unified feed. It's built around a `NewsSource` interface, so adding another site is a matter of writing one class; right now the only source wired up is fortuna.ge, scraped with Jsoup.

Each source is fetched on its own schedule (configurable per source, defaulting to 30 minutes), and results are held in a Caffeine cache that expires after 24 hours. The home page shows a combined, newest-first feed built from whatever's currently cached, and clicking an article opens a detail page with a handful of related articles pulled from the rest of the feed. Both pages are server-rendered with Thymeleaf.

## Adding a source

Implement `NewsSource` (or extend `AbstractNewsSource`, which already wires in a shared `RestTemplate` and an `enabled` flag), give it a name, a refresh interval, and a `fetchArticles()` method, then annotate it `@Component` so Spring picks it up automatically. `FortunaGeSource` is the reference implementation.

## Running it

```bash
./mvnw spring-boot:run
```

or with Docker:

```bash
docker build -t georgian-news-aggregator .
docker run -p 8080:8080 georgian-news-aggregator
```

Either way it starts on port 8080. Sources can be toggled off individually through `application.properties` (e.g. `source.fortuna.ge=false`).
