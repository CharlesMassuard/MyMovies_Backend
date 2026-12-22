package fr.charlesmassuard.mymovies_api.service;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

@Service
public class TmdbService {

    private final RestClient client;

    private static final String MOVIE_URL = "/movie/";
    private static final String TV_URL = "/tv/";
    private static final String PERSON_URL = "/person/";
    private static final String LANGUAGE = "language";
    private final I18nService i18n;

    private static final Duration LIST_TTL = Duration.ofMinutes(15);
    private static final Duration DETAIL_TTL = Duration.ofMinutes(30);
    private static final int MAX_CACHE_ENTRIES = 2500;

    private record CacheEntry<T>(T value, Instant expiresAt) {
        boolean isExpired() {
            return Instant.now().isAfter(expiresAt);
        }
    }

    private final Map<String, CacheEntry<Object>> cache = new ConcurrentHashMap<>();
    private final Map<String, CompletableFuture<Object>> inFlight = new ConcurrentHashMap<>();

    public TmdbService(@Value("${tmdb.api.token}") String token, I18nService i18n) {
        this.i18n = i18n;
        this.client = RestClient.builder()
            .baseUrl("https://api.themoviedb.org/3")
            .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + token)
            .defaultHeader(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
            .build();
    }

    @SuppressWarnings("unchecked")
    private <T> T cached(String key, Duration ttl, Supplier<T> loader) {
        CacheEntry<Object> existing = cache.get(key);
        if (existing != null && !existing.isExpired()) {
            return (T) existing.value();
        }
        CompletableFuture<Object> pending = new CompletableFuture<>();
        CompletableFuture<Object> active = inFlight.putIfAbsent(key, pending);
        if (active != null) {
            return (T) active.join();
        }
        try {
            if (cache.size() >= MAX_CACHE_ENTRIES) {
                cache.entrySet().removeIf(e -> e.getValue().isExpired());
                if (cache.size() >= MAX_CACHE_ENTRIES) {
                    cache.clear();
                }
            }
            T fresh = loader.get();
            if (fresh != null) {
                cache.put(key, new CacheEntry<>(fresh, Instant.now().plus(ttl)));
            }
            pending.complete(fresh);
            return fresh;
        } catch (RuntimeException ex) {
            pending.completeExceptionally(ex);
            throw ex;
        } finally {
            inFlight.remove(key, pending);
        }
    }

    public String getTrendingMovies() {
        String lang = i18n.tmdbLanguage();
        return cached("trending_movies:" + lang, LIST_TTL, () -> client.get()
            .uri("/discover/movie?include_adult=false&language=" + lang + "&page=1&sort_by=popularity.desc")
            .retrieve()
            .body(String.class));
    }

    public String getTrendingSeries() {
        String lang = i18n.tmdbLanguage();
        return cached("trending_series:" + lang, LIST_TTL, () -> client.get()
            .uri("/discover/tv?include_adult=false&language=" + lang + "&page=1&sort_by=popularity.desc")
            .retrieve()
            .body(String.class));
    }

    public String getMoviesInTheater() {
        String lang = i18n.tmdbLanguage();
        return cached("in_theater:" + lang, LIST_TTL, () -> client.get()
            .uri("/movie/now_playing?language=" + lang + "&region=FR&include_adult=false&page=1&sort_by=popularity.desc")
            .retrieve()
            .body(String.class));
    }

    public String getUpcomingMovies() {
        String lang = i18n.tmdbLanguage();
        return cached("upcoming_movies:" + lang, LIST_TTL, () -> client.get()
            .uri("/movie/upcoming?language=" + lang + "&region=FR&include_adult=false&page=1")
            .retrieve()
            .body(String.class));
    }

    public String getUpcomingSeries() {
        String lang = i18n.tmdbLanguage();
        String today = java.time.LocalDate.now().toString();
        return cached("upcoming_series:" + lang + ":" + today, LIST_TTL, () -> client.get()
            .uri("/discover/tv?include_adult=false&language=" + lang + "&page=1&sort_by=popularity.desc&first_air_date.gte=" + today)
            .retrieve()
            .body(String.class));
    }

    public String getTrendingMoviesDay() {
        String lang = i18n.tmdbLanguage();
        return cached("trending_movies_day:" + lang, LIST_TTL, () -> client.get()
            .uri("/trending/movie/day?language=" + lang + "&include_adult=false&page=1&sort_by=popularity.desc&region=FR")
            .retrieve()
            .body(String.class));
    }

    public String getTrendingSeriesDay() {
        String lang = i18n.tmdbLanguage();
        return cached("trending_series_day:" + lang, LIST_TTL, () -> client.get()
            .uri("/trending/tv/day?language=" + lang + "&include_adult=false&page=1&sort_by=popularity.desc&region=FR")
            .retrieve()
            .body(String.class));
    }

    public String getChristmasMovies() {
        String lang = i18n.tmdbLanguage();
        return cached("christmas_movies:" + lang, DETAIL_TTL, () -> client.get()
            .uri("/discover/movie?include_adult=false&language=" + lang + "&page=1&sort_by=popularity.desc&with_keywords=207317&vote_count.gte=40")
            .retrieve()
            .body(String.class));
    }

    public String getChristmasSeries() {
        String lang = i18n.tmdbLanguage();
        return cached("christmas_series:" + lang, DETAIL_TTL, () -> client.get()
            .uri("/discover/tv?include_adult=false&language=" + lang + "&page=1&sort_by=popularity.desc&with_keywords=207317&vote_count.gte=15")
            .retrieve()
            .body(String.class));
    }

    @SuppressWarnings("unchecked")
    public List<Map<String, Object>> getSpotlight() {
        String lang = i18n.tmdbLanguage();
        String langShort = i18n.cacheSuffix();
        String imgLangs = langShort + ",en,null";
        return cached("spotlight:" + lang, LIST_TTL, () -> {
            CompletableFuture<Map<String, Object>> moviesFuture = CompletableFuture.supplyAsync(() -> client.get()
                .uri("/trending/movie/day?language=" + lang + "&include_adult=false&page=1&region=FR")
                .retrieve()
                .body(new ParameterizedTypeReference<Map<String, Object>>() {}));
            CompletableFuture<Map<String, Object>> seriesFuture = CompletableFuture.supplyAsync(() -> client.get()
                .uri("/trending/tv/day?language=" + lang + "&include_adult=false&page=1&region=FR")
                .retrieve()
                .body(new ParameterizedTypeReference<Map<String, Object>>() {}));

            Map<String, Object> moviesRes = moviesFuture.join();
            Map<String, Object> seriesRes = seriesFuture.join();

            List<Map<String, Object>> combined = new ArrayList<>();
            if (moviesRes != null && moviesRes.get("results") instanceof List<?> mList) {
                for (Object o : mList) {
                    if (o instanceof Map<?, ?> m) {
                        Map<String, Object> copy = new HashMap<>((Map<String, Object>) m);
                        copy.put("media_type", "movie");
                        combined.add(copy);
                    }
                }
            }
            if (seriesRes != null && seriesRes.get("results") instanceof List<?> sList) {
                for (Object o : sList) {
                    if (o instanceof Map<?, ?> s) {
                        Map<String, Object> copy = new HashMap<>((Map<String, Object>) s);
                        copy.put("media_type", "serie");
                        combined.add(copy);
                    }
                }
            }

            combined.sort(Comparator.comparingDouble((Map<String, Object> m) -> {
                Object pop = m.get("popularity");
                return pop instanceof Number n ? n.doubleValue() : 0.0;
            }).reversed());

            List<Map<String, Object>> top = combined.stream().limit(8).toList();

            List<CompletableFuture<Map<String, Object>>> futures = top.stream()
                .map(item -> CompletableFuture.supplyAsync(() -> enrichSpotlightItem(item, lang, langShort, imgLangs)))
                .toList();

            return futures.stream().map(CompletableFuture::join).toList();
        });
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> enrichSpotlightItem(Map<String, Object> item, String lang, String langShort, String imgLangs) {
        Map<String, Object> slim = new HashMap<>();
        for (String key : List.of("id", "title", "name", "media_type", "backdrop_path", "poster_path",
                "overview", "release_date", "first_air_date", "vote_average", "popularity")) {
            if (item.containsKey(key)) {
                slim.put(key, item.get(key));
            }
        }
        try {
            String type = String.valueOf(item.get("media_type"));
            String id = String.valueOf(item.get("id"));
            String path = "serie".equals(type) ? TV_URL + id : MOVIE_URL + id;
            Map<String, Object> details = client.get()
                .uri(uriBuilder -> uriBuilder
                    .path(path)
                    .queryParam(LANGUAGE, lang)
                    .queryParam("append_to_response", "images")
                    .queryParam("include_image_language", imgLangs)
                    .build())
                .retrieve()
                .body(new ParameterizedTypeReference<Map<String, Object>>() {});

            if (details != null) {
                slim.put("genres", details.get("genres"));
                slim.put("runtime", details.get("runtime"));
                slim.put("number_of_seasons", details.get("number_of_seasons"));

                // Extract only the single best logo instead of dumping hundreds of backdrops/posters (~300KB -> ~5KB)
                Map<String, Object> bestLogo = pickBestLogo(details.get("images"), langShort);
                if (bestLogo != null) {
                    slim.put("logoPath", bestLogo.get("file_path"));
                    slim.put("logoWidth", bestLogo.get("width"));
                    slim.put("logoHeight", bestLogo.get("height"));
                    slim.put("images", Map.of("logos", List.of(bestLogo)));
                }
            }
        } catch (Exception ignored) {
            // Keep base item if enrichment fails
        }
        return slim;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> pickBestLogo(Object imagesObj, String langShort) {
        if (!(imagesObj instanceof Map<?, ?> images)) return null;
        if (!(images.get("logos") instanceof List<?> logos) || logos.isEmpty()) return null;

        Map<String, Object> langMatch = null;
        Map<String, Object> enMatch = null;
        Map<String, Object> nullMatch = null;
        Map<String, Object> first = null;

        for (Object o : logos) {
            if (!(o instanceof Map<?, ?> raw)) continue;
            Map<String, Object> logo = (Map<String, Object>) raw;
            if (first == null) first = logo;
            Object iso = logo.get("iso_639_1");
            if (langMatch == null && langShort.equals(iso)) langMatch = logo;
            else if (enMatch == null && "en".equals(iso)) enMatch = logo;
            else if (nullMatch == null && iso == null) nullMatch = logo;
        }

        Map<String, Object> chosen = langMatch != null ? langMatch
                : (enMatch != null ? enMatch : (nullMatch != null ? nullMatch : first));
        if (chosen == null) return null;

        Map<String, Object> compact = new HashMap<>();
        compact.put("file_path", chosen.get("file_path"));
        compact.put("iso_639_1", chosen.get("iso_639_1"));
        compact.put("width", chosen.get("width"));
        compact.put("height", chosen.get("height"));
        compact.put("aspect_ratio", chosen.get("aspect_ratio"));
        return compact;
    }

    public String getMovieGenres() {
        String lang = i18n.tmdbLanguage();
        return cached("genres_movie:" + lang, DETAIL_TTL, () -> client.get()
            .uri("/genre/movie/list?language=" + lang)
            .retrieve()
            .body(String.class));
    }

    public String getSerieGenres() {
        String lang = i18n.tmdbLanguage();
        return cached("genres_tv:" + lang, DETAIL_TTL, () -> client.get()
            .uri("/genre/tv/list?language=" + lang)
            .retrieve()
            .body(String.class));
    }

    public String discoverMovies(String genre, Integer year, Double minRating, String sortBy, String provider, int page) {
        String lang = i18n.tmdbLanguage();
        String cacheKey = String.format("disc_m:%s:%s:%s:%s:%s:%s:%d", lang, genre, year, minRating, sortBy, provider, page);
        return cached(cacheKey, LIST_TTL, () -> client.get()
            .uri(uriBuilder -> {
                var b = uriBuilder.path("/discover/movie")
                    .queryParam(LANGUAGE, lang)
                    .queryParam("include_adult", "false")
                    .queryParam("page", page)
                    .queryParam("sort_by", (sortBy != null && !sortBy.isBlank()) ? sortBy : "popularity.desc");
                if (genre != null && !genre.isBlank()) b.queryParam("with_genres", genre);
                if (year != null) b.queryParam("primary_release_year", year);
                if (minRating != null && minRating > 0) {
                    b.queryParam("vote_average.gte", minRating);
                    b.queryParam("vote_count.gte", 50);
                }
                if (provider != null && !provider.isBlank()) {
                    b.queryParam("with_watch_providers", provider);
                    b.queryParam("watch_region", "FR");
                    b.queryParam("with_watch_monetization_types", "flatrate");
                }
                return b.build();
            })
            .retrieve()
            .body(String.class));
    }

    public String discoverSeries(String genre, Integer year, Double minRating, String sortBy, String provider, int page) {
        String lang = i18n.tmdbLanguage();
        String cacheKey = String.format("disc_s:%s:%s:%s:%s:%s:%s:%d", lang, genre, year, minRating, sortBy, provider, page);
        return cached(cacheKey, LIST_TTL, () -> client.get()
            .uri(uriBuilder -> {
                var b = uriBuilder.path("/discover/tv")
                    .queryParam(LANGUAGE, lang)
                    .queryParam("include_adult", "false")
                    .queryParam("page", page)
                    .queryParam("sort_by", (sortBy != null && !sortBy.isBlank()) ? sortBy : "popularity.desc");
                if (genre != null && !genre.isBlank()) b.queryParam("with_genres", genre);
                if (year != null) b.queryParam("first_air_date_year", year);
                if (minRating != null && minRating > 0) {
                    b.queryParam("vote_average.gte", minRating);
                    b.queryParam("vote_count.gte", 50);
                }
                if (provider != null && !provider.isBlank()) {
                    b.queryParam("with_watch_providers", provider);
                    b.queryParam("watch_region", "FR");
                    b.queryParam("with_watch_monetization_types", "flatrate");
                }
                return b.build();
            })
            .retrieve()
            .body(String.class));
    }

    public String searchMovies(String query) {
        return client.get()
            .uri(uriBuilder -> uriBuilder
                .path("/search/movie")
                .queryParam("query", query)
                .queryParam(LANGUAGE, i18n.tmdbLanguage())
                .queryParam("include_adult", "false")
                .queryParam("page", "1")
                .build())
            .retrieve()
            .body(String.class);
    }

    public String searchSeries(String query) {
        return client.get()
            .uri(uriBuilder -> uriBuilder
                .path("/search/tv")
                .queryParam("query", query)
                .queryParam(LANGUAGE, i18n.tmdbLanguage())
                .queryParam("include_adult", "false")
                .queryParam("page", "1")
                .build())
            .retrieve()
            .body(String.class);
    }

    public String searchPeople(String query) {
        return client.get()
            .uri(uriBuilder -> uriBuilder
                .path("/search/person")
                .queryParam("query", query)
                .queryParam(LANGUAGE, i18n.tmdbLanguage())
                .queryParam("include_adult", "false")
                .queryParam("page", "1")
                .build())
            .retrieve()
            .body(String.class);
    }

    public String getMovieDetails(String id) {
        String lang = i18n.tmdbLanguage();
        String imageLangs = i18n.cacheSuffix() + ",en,null";
        return cached("movie_details:" + id + ":" + lang, DETAIL_TTL, () -> client.get()
            .uri(uriBuilder -> uriBuilder
                .path(MOVIE_URL + id)
                .queryParam(LANGUAGE, lang)
                .queryParam("append_to_response", "images,release_dates,credits,videos,recommendations,watch/providers,keywords")
                .queryParam("include_image_language", imageLangs)
                .build())
            .retrieve()
            .body(String.class));
    }

    public String getSerieDetails(String id) {
        String lang = i18n.tmdbLanguage();
        String imageLangs = i18n.cacheSuffix() + ",en,null";
        return cached("serie_details:" + id + ":" + lang, DETAIL_TTL, () -> client.get()
            .uri(uriBuilder -> uriBuilder
                .path(TV_URL + id)
                .queryParam(LANGUAGE, lang)
                .queryParam("append_to_response", "images,content_ratings,credits,aggregate_credits,videos,recommendations,watch/providers,keywords")
                .queryParam("include_image_language", imageLangs)
                .build())
            .retrieve()
            .body(String.class));
    }

    public String getCollectionDetails(String id) {
        String lang = i18n.tmdbLanguage();
        return cached("collection:" + id + ":" + lang, DETAIL_TTL, () -> client.get()
            .uri(uriBuilder -> uriBuilder
                .path("/collection/" + id)
                .queryParam(LANGUAGE, lang)
                .build())
            .retrieve()
            .body(String.class));
    }

    public Map<String, Object> getCollectionDetailsMap(int id, String lang) {
        String resolvedLang = (lang != null && !lang.isBlank()) ? lang : i18n.tmdbLanguage();
        return cached("collection_map:" + id + ":" + resolvedLang, DETAIL_TTL, () -> client.get()
            .uri("/collection/" + id + "?language=" + resolvedLang)
            .retrieve()
            .body(new ParameterizedTypeReference<Map<String, Object>>() {}));
    }

    public Map<String, Object> getMovieDetailsMap(int id) {
        return getMovieDetailsMap(id, i18n.tmdbLanguage());
    }

    public Map<String, Object> getMovieDetailsMap(int id, String lang) {
        String resolvedLang = (lang != null && !lang.isBlank()) ? lang : i18n.tmdbLanguage();
        return cached("movie_map:" + id + ":" + resolvedLang, DETAIL_TTL, () -> client.get()
            .uri(MOVIE_URL + id + "?language=" + resolvedLang)
            .retrieve()
            .body(new ParameterizedTypeReference<Map<String, Object>>() {}));
    }

    public Map<String, Object> getMovieDetailsWithCreditsMap(int id, String lang) {
        String resolvedLang = (lang != null && !lang.isBlank()) ? lang : i18n.tmdbLanguage();
        return cached("movie_det_cred:" + id + ":" + resolvedLang, DETAIL_TTL, () -> client.get()
            .uri(MOVIE_URL + id + "?language=" + resolvedLang + "&append_to_response=credits")
            .retrieve()
            .body(new ParameterizedTypeReference<Map<String, Object>>() {}));
    }

    public Map<String, Object> getSerieDetailsMap(int id) {
        return getSerieDetailsMap(id, i18n.tmdbLanguage());
    }

    public Map<String, Object> getSerieDetailsMap(int id, String lang) {
        String resolvedLang = (lang != null && !lang.isBlank()) ? lang : i18n.tmdbLanguage();
        return cached("serie_map:" + id + ":" + resolvedLang, DETAIL_TTL, () -> client.get()
            .uri(TV_URL + id + "?language=" + resolvedLang)
            .retrieve()
            .body(new ParameterizedTypeReference<Map<String, Object>>() {}));
    }

    public String getSerieSeasonDetails(String id, String seasonNumber) {
        String lang = i18n.tmdbLanguage();
        return cached("season:" + id + ":" + seasonNumber + ":" + lang, DETAIL_TTL, () -> client.get()
            .uri(uriBuilder -> uriBuilder
                .path(TV_URL + id + "/season/" + seasonNumber)
                .queryParam(LANGUAGE, lang)
                .build())
            .retrieve()
            .body(String.class));
    }

    public Map<String, Object> getSerieSeasonDetailsMap(int id, int seasonNumber) {
        String lang = i18n.tmdbLanguage();
        return cached("season_map:" + id + ":" + seasonNumber + ":" + lang, DETAIL_TTL, () -> client.get()
            .uri(TV_URL + id + "/season/" + seasonNumber + "?language=" + lang)
            .retrieve()
            .body(new ParameterizedTypeReference<Map<String, Object>>() {}));
    }

    public String getSerieEpisodeDetails(String id, String seasonNumber, String episodeNumber) {
        return client.get()
            .uri(uriBuilder -> uriBuilder
                .path(TV_URL + id + "/season/" + seasonNumber + "/episode/" + episodeNumber)
                .queryParam(LANGUAGE, i18n.tmdbLanguage())
                .build())
            .retrieve()
            .body(String.class);
    }

    public String getMovieCredits(String id) {
        String lang = i18n.tmdbLanguage();
        return cached("movie_credits:" + id + ":" + lang, DETAIL_TTL, () -> client.get()
            .uri(uriBuilder -> uriBuilder
                .path(MOVIE_URL + id + "/credits")
                .queryParam(LANGUAGE, lang)
                .build())
            .retrieve()
            .body(String.class));
    }

    public Map<String, Object> getMovieCreditsMap(int id) {
        return cached("movie_credits_map:" + id, DETAIL_TTL, () -> client.get()
            .uri(MOVIE_URL + id + "/credits?language=en-US")
            .retrieve()
            .body(new ParameterizedTypeReference<Map<String, Object>>() {}));
    }

    public String getSerieCredits(String id) {
        String lang = i18n.tmdbLanguage();
        return cached("serie_credits:" + id + ":" + lang, DETAIL_TTL, () -> client.get()
            .uri(uriBuilder -> uriBuilder
                .path(TV_URL + id + "/credits")
                .queryParam(LANGUAGE, lang)
                .build())
            .retrieve()
            .body(String.class));
    }

    public Map<String, Object> getSerieCreditsMap(int id) {
        return cached("serie_credits_map:" + id, DETAIL_TTL, () -> client.get()
            .uri(TV_URL + id + "/credits?language=en-US")
            .retrieve()
            .body(new ParameterizedTypeReference<Map<String, Object>>() {}));
    }

    public String getMovieSimilar(String id) {
        String lang = i18n.tmdbLanguage();
        return cached("movie_sim:" + id + ":" + lang, DETAIL_TTL, () -> client.get()
            .uri(uriBuilder -> uriBuilder
                .path(MOVIE_URL + id + "/recommendations")
                .queryParam(LANGUAGE, lang)
                .build())
            .retrieve()
            .body(String.class));
    }

    public String getSerieSimilar(String id) {
        String lang = i18n.tmdbLanguage();
        return cached("serie_sim:" + id + ":" + lang, DETAIL_TTL, () -> client.get()
            .uri(uriBuilder -> uriBuilder
                .path(TV_URL + id + "/recommendations")
                .queryParam(LANGUAGE, lang)
                .build())
            .retrieve()
            .body(String.class));
    }

    public String getMovieVideos(String id) {
        String lang = i18n.tmdbLanguage();
        return cached("movie_vid:" + id + ":" + lang, DETAIL_TTL, () -> client.get()
            .uri(uriBuilder -> uriBuilder
                .path(MOVIE_URL + id + "/videos")
                .queryParam(LANGUAGE, lang)
                .build())
            .retrieve()
            .body(String.class));
    }

    public String getSerieVideos(String id) {
        String lang = i18n.tmdbLanguage();
        return cached("serie_vid:" + id + ":" + lang, DETAIL_TTL, () -> client.get()
            .uri(uriBuilder -> uriBuilder
                .path(TV_URL + id + "/videos")
                .queryParam(LANGUAGE, lang)
                .build())
            .retrieve()
            .body(String.class));
    }

    public String getMovieProviders(String id) {
        return cached("movie_prov:" + id, DETAIL_TTL, () -> client.get()
            .uri(uriBuilder -> uriBuilder
                .path(MOVIE_URL + id + "/watch/providers")
                .build())
            .retrieve()
            .body(String.class));
    }

    public String getSerieProviders(String id) {
        return cached("serie_prov:" + id, DETAIL_TTL, () -> client.get()
            .uri(uriBuilder -> uriBuilder
                .path(TV_URL + id + "/watch/providers")
                .build())
            .retrieve()
            .body(String.class));
    }

    public Map<String, Object> getMovieRecommendationsMap(int id) {
        return client.get()
            .uri(uriBuilder -> uriBuilder
                .path(MOVIE_URL + id + "/recommendations")
                .queryParam(LANGUAGE, i18n.tmdbLanguage())
                .build())
            .retrieve()
            .body(new ParameterizedTypeReference<Map<String, Object>>() {});
    }

    public Map<String, Object> getSerieRecommendationsMap(int id) {
        return client.get()
            .uri(uriBuilder -> uriBuilder
                .path(TV_URL + id + "/recommendations")
                .queryParam(LANGUAGE, i18n.tmdbLanguage())
                .build())
            .retrieve()
            .body(new ParameterizedTypeReference<Map<String, Object>>() {});
    }

    public String getPersonDetails(String id) {
        String lang = i18n.tmdbLanguage();
        return cached("person_det:" + id + ":" + lang, DETAIL_TTL, () -> client.get()
            .uri(uriBuilder -> uriBuilder
                .path(PERSON_URL + id)
                .queryParam(LANGUAGE, lang)
                .build())
            .retrieve()
            .body(String.class));
    }

    public String getPersonCredits(String id) {
        String lang = i18n.tmdbLanguage();
        return cached("person_cred:" + id + ":" + lang, DETAIL_TTL, () -> client.get()
            .uri(uriBuilder -> uriBuilder
                .path(PERSON_URL + id + "/combined_credits")
                .queryParam(LANGUAGE, lang)
                .build())
            .retrieve()
            .body(String.class));
    }

    public Map<String, Object> getPersonCreditsMap(int id) {
        String lang = i18n.tmdbLanguage();
        return cached("person_cred_map:" + id + ":" + lang, DETAIL_TTL, () -> client.get()
            .uri(uriBuilder -> uriBuilder
                .path(PERSON_URL + id + "/combined_credits")
                .queryParam(LANGUAGE, lang)
                .build())
            .retrieve()
            .body(new ParameterizedTypeReference<Map<String, Object>>() {}));
    }

    public String getPersonExternalIds(String id) {
        return cached("person_ext:" + id, DETAIL_TTL, () -> client.get()
            .uri(uriBuilder -> uriBuilder
                .path(PERSON_URL + id + "/external_ids")
                .build())
            .retrieve()
            .body(String.class));
    }

    public byte[] fetchTmdbImage(String size, String path) {
        if (size == null || path == null
            || !size.matches("^(w185|w342|w500|w780|w1280|h632|original)$")
            || !path.matches("^/[A-Za-z0-9_.-]+\\.(jpg|jpeg|png|webp)$")) {
            throw new IllegalArgumentException("Invalid TMDB image parameters");
        }
        return RestClient.create()
            .get()
            .uri("https://image.tmdb.org/t/p/" + size + path)
            .retrieve()
            .body(byte[].class);
    }
}
