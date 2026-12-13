package fr.charlesmassuard.mymovies_api.service;

import fr.charlesmassuard.mymovies_api.exceptions.UserException;
import fr.charlesmassuard.mymovies_api.model.MovieWatchHistory;
import fr.charlesmassuard.mymovies_api.model.SerieWatchHistory;
import fr.charlesmassuard.mymovies_api.model.Status;
import fr.charlesmassuard.mymovies_api.model.User;
import fr.charlesmassuard.mymovies_api.model.UserMovie;
import fr.charlesmassuard.mymovies_api.model.UserSerie;
import fr.charlesmassuard.mymovies_api.repository.UserMovieRepository;
import fr.charlesmassuard.mymovies_api.repository.UserRepository;
import fr.charlesmassuard.mymovies_api.repository.UserSerieRepository;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class UserStatsService {

    private static final int MAX_WORKS_TO_ANALYZE = 60;
    private static final int MAX_CAST_PER_WORK = 8;
    private static final Duration USER_STATS_TTL = Duration.ofMinutes(15);

    private record StatsCacheEntry<T>(T value, Instant expiresAt) {
        boolean isExpired() {
            return Instant.now().isAfter(expiresAt);
        }
    }

    private final Map<String, StatsCacheEntry<Map<String, Object>>> insightsCache = new ConcurrentHashMap<>();
    private final Map<String, StatsCacheEntry<List<Map<String, Object>>>> sagasCache = new ConcurrentHashMap<>();

    private final UserRepository userRepository;
    private final UserMovieRepository userMovieRepository;
    private final UserSerieRepository userSerieRepository;
    private final TmdbService tmdbService;
    private final I18nService i18n;

    private record WatchedWorkRef(boolean isMovie, int mediaId, boolean inYear, boolean inMonth, LocalDateTime sortDate) {}

    private static class ArtistCounter {
        final int id;
        final String name;
        final String profilePath;
        int count = 0;

        ArtistCounter(int id, String name, String profilePath) {
            this.id = id;
            this.name = name;
            this.profilePath = profilePath;
        }
    }

    public Map<String, Object> getTopWatchedArtists(String userEmail) throws UserException {
        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));

        LocalDate today = LocalDate.now();
        int currentYear = today.getYear();
        int recapYear = (today.getMonthValue() == 1 && today.getDayOfMonth() <= 10)
            ? currentYear - 1
            : currentYear;
        int currentMonth = today.getMonthValue();

        List<WatchedWorkRef> works = new ArrayList<>();

        for (UserMovie um : userMovieRepository.findAllByUserId(user.getId())) {
            if (um.getStatus() != Status.WATCHED || um.getMovie() == null) continue;
            boolean inYear = matchesYear(um.getDateViewed(), recapYear);
            boolean inMonth = matchesMonth(um.getDateViewed(), currentYear, currentMonth);
            LocalDateTime latest = um.getDateViewed();
            if (um.getWatchHistories() != null) {
                for (MovieWatchHistory h : um.getWatchHistories()) {
                    if (matchesYear(h.getDateViewed(), recapYear)) inYear = true;
                    if (matchesMonth(h.getDateViewed(), currentYear, currentMonth)) inMonth = true;
                    if (h.getDateViewed() != null && (latest == null || h.getDateViewed().isAfter(latest))) {
                        latest = h.getDateViewed();
                    }
                }
            }
            works.add(new WatchedWorkRef(true, um.getMovie().getId(), inYear, inMonth, latest));
        }

        for (UserSerie us : userSerieRepository.findAllByUserId(user.getId())) {
            if (us.getStatus() != Status.WATCHED || us.getSerie() == null) continue;
            boolean inYear = matchesYear(us.getDateViewed(), recapYear);
            boolean inMonth = matchesMonth(us.getDateViewed(), currentYear, currentMonth);
            LocalDateTime latest = us.getDateViewed();
            if (us.getWatchHistories() != null) {
                for (SerieWatchHistory h : us.getWatchHistories()) {
                    if (matchesYear(h.getDateViewed(), recapYear)) inYear = true;
                    if (matchesMonth(h.getDateViewed(), currentYear, currentMonth)) inMonth = true;
                    if (h.getDateViewed() != null && (latest == null || h.getDateViewed().isAfter(latest))) {
                        latest = h.getDateViewed();
                    }
                }
            }
            works.add(new WatchedWorkRef(false, us.getSerie().getId(), inYear, inMonth, latest));
        }

        // Prioritize most recently watched works when user has a very large library
        works.sort(Comparator.comparing(
            (WatchedWorkRef w) -> w.sortDate() != null ? w.sortDate() : LocalDateTime.MIN,
            Comparator.reverseOrder()
        ));
        List<WatchedWorkRef> targetWorks = works.size() > MAX_WORKS_TO_ANALYZE
            ? works.subList(0, MAX_WORKS_TO_ANALYZE)
            : works;

        Map<Integer, ArtistCounter> allCounts = new HashMap<>();
        Map<Integer, ArtistCounter> yearCounts = new HashMap<>();
        Map<Integer, ArtistCounter> monthCounts = new HashMap<>();

        if (!targetWorks.isEmpty()) {
            ExecutorService pool = Executors.newFixedThreadPool(Math.min(6, targetWorks.size()));
            try {
                List<CompletableFuture<Map.Entry<WatchedWorkRef, Map<String, Object>>>> futures = targetWorks.stream()
                    .map(w -> CompletableFuture.supplyAsync(() -> {
                        try {
                            Map<String, Object> credits = w.isMovie()
                                ? tmdbService.getMovieCreditsMap(w.mediaId())
                                : tmdbService.getSerieCreditsMap(w.mediaId());
                            return Map.entry(w, credits != null ? credits : Map.<String, Object>of());
                        } catch (Exception ignored) {
                            return Map.entry(w, Map.<String, Object>of());
                        }
                    }, pool))
                    .toList();

                for (CompletableFuture<Map.Entry<WatchedWorkRef, Map<String, Object>>> future : futures) {
                    Map.Entry<WatchedWorkRef, Map<String, Object>> entry = future.join();
                    WatchedWorkRef work = entry.getKey();
                    Map<String, Object> credits = entry.getValue();
                    if (credits.isEmpty()) continue;

                    Set<Integer> seenInWork = new HashSet<>();

                    if (credits.get("cast") instanceof List<?> castList) {
                        int taken = 0;
                        for (Object obj : castList) {
                            if (taken >= MAX_CAST_PER_WORK) break;
                            if (!(obj instanceof Map<?, ?> person)) continue;
                            if (registerPerson(person, seenInWork, work, allCounts, yearCounts, monthCounts)) {
                                taken++;
                            }
                        }
                    }

                    if (credits.get("crew") instanceof List<?> crewList) {
                        for (Object obj : crewList) {
                            if (!(obj instanceof Map<?, ?> person)) continue;
                            Object job = person.get("job");
                            if ("Director".equals(job) || "Creator".equals(job)) {
                                registerPerson(person, seenInWork, work, allCounts, yearCounts, monthCounts);
                            }
                        }
                    }
                }
            } finally {
                pool.shutdown();
            }
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("all", pickTop(allCounts));
        result.put("year", pickTop(yearCounts));
        result.put("month", pickTop(monthCounts));
        return result;
    }

    private boolean registerPerson(
        Map<?, ?> person,
        Set<Integer> seenInWork,
        WatchedWorkRef work,
        Map<Integer, ArtistCounter> allCounts,
        Map<Integer, ArtistCounter> yearCounts,
        Map<Integer, ArtistCounter> monthCounts
    ) {
        int id = person.get("id") instanceof Number n ? n.intValue() : 0;
        String name = person.get("name") instanceof String s ? s.trim() : "";
        if (id == 0 || name.isEmpty() || !seenInWork.add(id)) return false;

        String profile = person.get("profile_path") instanceof String s ? s : "";
        allCounts.computeIfAbsent(id, k -> new ArtistCounter(id, name, profile)).count++;
        if (work.inYear()) {
            yearCounts.computeIfAbsent(id, k -> new ArtistCounter(id, name, profile)).count++;
        }
        if (work.inMonth()) {
            monthCounts.computeIfAbsent(id, k -> new ArtistCounter(id, name, profile)).count++;
        }
        return true;
    }

    private Map<String, Object> pickTop(Map<Integer, ArtistCounter> counts) {
        if (counts.isEmpty()) return null;

        List<ArtistCounter> sorted = counts.values().stream()
            .sorted(Comparator.comparingInt((ArtistCounter a) -> a.count).reversed())
            .toList();

        ArtistCounter top = sorted.get(0);
        // Require at least 2 works AND strictly ahead of the runner-up (no ties)
        if (top.count < 2) return null;
        if (sorted.size() > 1 && sorted.get(1).count >= top.count) return null;

        return Map.<String, Object>of(
            "id", top.id,
            "name", top.name,
            "count", top.count,
            "profilePath", top.profilePath != null ? top.profilePath : ""
        );
    }

    private boolean matchesYear(LocalDateTime dt, int year) {
        return dt != null && dt.getYear() > 1970 && dt.getYear() == year;
    }

    private boolean matchesMonth(LocalDateTime dt, int year, int month) {
        return dt != null && dt.getYear() > 1970 && dt.getYear() == year && dt.getMonthValue() == month;
    }

    private static class GenreCounter {
        final int id;
        final String name;
        int count = 0;

        GenreCounter(int id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    private static class DirectorCounter {
        final int id;
        final String name;
        final String profilePath;
        int count = 0;
        double ratingSum = 0;
        int ratedCount = 0;

        DirectorCounter(int id, String name, String profilePath) {
            this.id = id;
            this.name = name;
            this.profilePath = profilePath;
        }
    }

    private record InsightWorkRef(boolean isMovie, int mediaId, int rating, LocalDateTime sortDate) {}

    public Map<String, Object> getUserInsights(String userEmail) throws UserException {
        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));

        String lang = i18n.tmdbLanguage();
        List<InsightWorkRef> works = new ArrayList<>();

        for (UserMovie um : userMovieRepository.findAllByUserId(user.getId())) {
            if (um.getStatus() != Status.WATCHED || um.getMovie() == null) continue;
            works.add(new InsightWorkRef(true, um.getMovie().getId(), um.getRating(), um.getDateViewed()));
        }
        for (UserSerie us : userSerieRepository.findAllByUserId(user.getId())) {
            if (us.getStatus() != Status.WATCHED || us.getSerie() == null) continue;
            works.add(new InsightWorkRef(false, us.getSerie().getId(), us.getRating(), us.getDateViewed()));
        }

        works.sort(Comparator.comparing(
            (InsightWorkRef w) -> w.sortDate() != null ? w.sortDate() : LocalDateTime.MIN,
            Comparator.reverseOrder()
        ));
        String signature = works.size() + ":" + (works.isEmpty() ? "0" : works.get(0).mediaId() + ":" + works.get(0).sortDate());
        String cacheKey = user.getId() + ":" + lang + ":" + signature;
        StatsCacheEntry<Map<String, Object>> cached = insightsCache.get(cacheKey);
        if (cached != null && !cached.isExpired()) {
            return cached.value();
        }

        List<InsightWorkRef> target = works.size() > 50 ? works.subList(0, 50) : works;

        Map<Integer, GenreCounter> genreCounts = new HashMap<>();
        Map<Integer, DirectorCounter> directorCounts = new HashMap<>();

        if (!target.isEmpty()) {
            ExecutorService pool = Executors.newFixedThreadPool(Math.min(6, target.size()));
            try {
                record WorkMeta(InsightWorkRef ref, Map<String, Object> details) {}
                List<CompletableFuture<WorkMeta>> futures = target.stream()
                    .map(w -> CompletableFuture.supplyAsync(() -> {
                        Map<String, Object> details = Map.of();
                        try {
                            details = w.isMovie()
                                ? tmdbService.getMovieDetailsWithCreditsMap(w.mediaId(), lang)
                                : tmdbService.getSerieDetailsMap(w.mediaId(), lang);
                            if (details == null) details = Map.of();
                        } catch (Exception ignored) {}
                        return new WorkMeta(w, details);
                    }, pool))
                    .toList();

                for (CompletableFuture<WorkMeta> f : futures) {
                    WorkMeta meta;
                    try {
                        meta = f.get(10, TimeUnit.SECONDS);
                    } catch (Exception ignored) {
                        continue;
                    }
                    InsightWorkRef ref = meta.ref();

                    // Genres
                    if (meta.details().get("genres") instanceof List<?> genresList) {
                        Set<Integer> seenGenres = new HashSet<>();
                        for (Object gObj : genresList) {
                            if (!(gObj instanceof Map<?, ?> g)) continue;
                            int gId = g.get("id") instanceof Number n ? n.intValue() : 0;
                            String gName = g.get("name") instanceof String s ? s.trim() : "";
                            if (gId == 0 || gName.isEmpty() || !seenGenres.add(gId)) continue;
                            genreCounts.computeIfAbsent(gId, k -> new GenreCounter(gId, gName)).count++;
                        }
                    }

                    // Directors (movies) & Creators (series)
                    Set<Integer> seenDirectors = new HashSet<>();
                    if (ref.isMovie()) {
                        if (meta.details().get("credits") instanceof Map<?, ?> creditsMap
                            && creditsMap.get("crew") instanceof List<?> crewList) {
                            for (Object cObj : crewList) {
                                if (!(cObj instanceof Map<?, ?> p)) continue;
                                if (!"Director".equals(p.get("job"))) continue;
                                registerDirector(p, seenDirectors, ref.rating(), directorCounts);
                            }
                        }
                    } else {
                        if (meta.details().get("created_by") instanceof List<?> creatorsList) {
                            for (Object cObj : creatorsList) {
                                if (!(cObj instanceof Map<?, ?> p)) continue;
                                registerDirector(p, seenDirectors, ref.rating(), directorCounts);
                            }
                        }
                    }
                }
            } finally {
                pool.shutdownNow();
            }
        }

        int totalWatched = target.size();
        List<GenreCounter> sortedGenres = genreCounts.values().stream()
            .sorted(Comparator.comparingInt((GenreCounter g) -> g.count).reversed().thenComparing(g -> g.name, String.CASE_INSENSITIVE_ORDER))
            .limit(7)
            .toList();
        int maxGenreCount = sortedGenres.isEmpty() ? 0 : sortedGenres.get(0).count;

        List<Map<String, Object>> topGenres = new ArrayList<>();
        for (GenreCounter g : sortedGenres) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", g.id);
            item.put("name", g.name);
            item.put("count", g.count);
            item.put("pct", totalWatched > 0 ? Math.round((g.count * 100.0) / totalWatched) : 0);
            item.put("barPct", maxGenreCount > 0 ? Math.round((g.count * 100.0) / maxGenreCount) : 0);
            topGenres.add(item);
        }

        List<DirectorCounter> sortedDirectors = directorCounts.values().stream()
            .sorted(Comparator
                .comparingInt((DirectorCounter d) -> d.count).reversed()
                .thenComparingDouble((DirectorCounter d) -> d.ratedCount > 0 ? -(d.ratingSum / d.ratedCount) : 0)
                .thenComparing(d -> d.name, String.CASE_INSENSITIVE_ORDER))
            .limit(6)
            .toList();

        List<Map<String, Object>> topDirectors = new ArrayList<>();
        for (DirectorCounter d : sortedDirectors) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", d.id);
            item.put("name", d.name);
            item.put("count", d.count);
            item.put("profilePath", d.profilePath != null ? d.profilePath : "");
            item.put("avgRating", d.ratedCount > 0 ? Math.round((d.ratingSum / d.ratedCount) * 10.0) / 10.0 : 0);
            topDirectors.add(item);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("topGenres", topGenres);
        result.put("topDirectors", topDirectors);
        result.put("analyzedWorks", totalWatched);
        if (insightsCache.size() > 200) insightsCache.clear();
        insightsCache.put(cacheKey, new StatsCacheEntry<>(result, Instant.now().plus(USER_STATS_TTL)));
        return result;
    }

    private void registerDirector(
        Map<?, ?> person,
        Set<Integer> seenInWork,
        int workRating,
        Map<Integer, DirectorCounter> directorCounts
    ) {
        int id = person.get("id") instanceof Number n ? n.intValue() : 0;
        String name = person.get("name") instanceof String s ? s.trim() : "";
        if (id == 0 || name.isEmpty() || !seenInWork.add(id)) return;
        String profile = person.get("profile_path") instanceof String s ? s : "";
        DirectorCounter counter = directorCounts.computeIfAbsent(id, k -> new DirectorCounter(id, name, profile));
        counter.count++;
        if (workRating > 0) {
            counter.ratingSum += workRating;
            counter.ratedCount++;
        }
    }

    public List<Map<String, Object>> getUserSagas(String userEmail) throws UserException {
        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));

        String lang = i18n.tmdbLanguage();
        List<UserMovie> allUserMovies = userMovieRepository.findAllByUserId(user.getId());
        Map<Integer, UserMovie> userMovieById = new HashMap<>();
        List<UserMovie> watchedMovies = new ArrayList<>();

        for (UserMovie um : allUserMovies) {
            if (um.getMovie() == null) continue;
            userMovieById.put(um.getMovie().getId(), um);
            if (um.getStatus() == Status.WATCHED) {
                watchedMovies.add(um);
            }
        }

        if (watchedMovies.isEmpty()) return List.of();

        watchedMovies.sort(Comparator.comparing(
            (UserMovie um) -> um.getDateViewed() != null ? um.getDateViewed() : LocalDateTime.MIN,
            Comparator.reverseOrder()
        ));
        String signature = watchedMovies.size() + ":" + watchedMovies.get(0).getMovie().getId() + ":" + watchedMovies.get(0).getDateViewed();
        String cacheKey = user.getId() + ":" + lang + ":" + signature;
        StatsCacheEntry<List<Map<String, Object>>> cachedSagas = sagasCache.get(cacheKey);
        if (cachedSagas != null && !cachedSagas.isExpired()) {
            return cachedSagas.value();
        }

        List<UserMovie> targetMovies = watchedMovies.size() > 60 ? watchedMovies.subList(0, 60) : watchedMovies;

        Set<Integer> collectionIds = new HashSet<>();
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(6, targetMovies.size()));
        try {
            List<CompletableFuture<Integer>> detFutures = targetMovies.stream()
                .map(um -> CompletableFuture.supplyAsync(() -> {
                    try {
                        Map<String, Object> det = tmdbService.getMovieDetailsWithCreditsMap(um.getMovie().getId(), lang);
                        if (det != null && det.get("belongs_to_collection") instanceof Map<?, ?> col) {
                            if (col.get("id") instanceof Number n) return n.intValue();
                        }
                    } catch (Exception ignored) {}
                    return 0;
                }, pool))
                .toList();

            for (CompletableFuture<Integer> f : detFutures) {
                try {
                    int cid = f.get(10, TimeUnit.SECONDS);
                    if (cid > 0) collectionIds.add(cid);
                } catch (Exception ignored) {}
            }

            if (collectionIds.isEmpty()) {
                sagasCache.put(cacheKey, new StatsCacheEntry<>(List.of(), Instant.now().plus(USER_STATS_TTL)));
                return List.of();
            }

            List<CompletableFuture<Map<String, Object>>> colFutures = collectionIds.stream()
                .map(cid -> CompletableFuture.supplyAsync(() -> {
                    try {
                        Map<String, Object> col = tmdbService.getCollectionDetailsMap(cid, lang);
                        return col != null ? col : Map.<String, Object>of();
                    } catch (Exception ignored) {
                        return Map.<String, Object>of();
                    }
                }, pool))
                .toList();

            LocalDate today = LocalDate.now();
            List<Map<String, Object>> sagas = new ArrayList<>();

            for (CompletableFuture<Map<String, Object>> f : colFutures) {
                Map<String, Object> col;
                try {
                    col = f.get(10, TimeUnit.SECONDS);
                } catch (Exception ignored) {
                    continue;
                }
                if (col.isEmpty() || !(col.get("parts") instanceof List<?> rawParts)) continue;

                int colId = col.get("id") instanceof Number n ? n.intValue() : 0;
                String colName = col.get("name") instanceof String s ? s.trim() : "";
                if (colId == 0 || colName.isEmpty()) continue;

                List<Map<String, Object>> parts = new ArrayList<>();
                for (Object pObj : rawParts) {
                    if (!(pObj instanceof Map<?, ?> p)) continue;
                    int pId = p.get("id") instanceof Number n ? n.intValue() : 0;
                    String pTitle = p.get("title") instanceof String s ? s.trim() : "";
                    if (pId == 0 || pTitle.isEmpty()) continue;

                    String releaseDate = p.get("release_date") instanceof String s ? s.trim() : "";
                    boolean released = false;
                    if (!releaseDate.isEmpty()) {
                        try {
                            released = !LocalDate.parse(releaseDate).isAfter(today);
                        } catch (Exception ignored) {}
                    }

                    UserMovie um = userMovieById.get(pId);
                    boolean isWatched = um != null && um.getStatus() == Status.WATCHED;

                    Map<String, Object> partDto = new LinkedHashMap<>();
                    partDto.put("id", pId);
                    partDto.put("title", pTitle);
                    partDto.put("posterPath", p.get("poster_path") instanceof String s ? s : "");
                    partDto.put("releaseDate", releaseDate);
                    partDto.put("released", released);
                    partDto.put("watched", isWatched);
                    partDto.put("status", um != null ? um.getStatus().name() : "UNDEFINED");
                    partDto.put("rating", um != null ? um.getRating() : 0);
                    parts.add(partDto);
                }

                // Sort parts chronologically (undated/upcoming last)
                parts.sort(Comparator.comparing(p -> {
                    String d = String.valueOf(p.get("releaseDate"));
                    return d.isEmpty() ? "9999-12-31" : d;
                }));

                int releasedTotal = 0;
                int watchedCount = 0;
                int upcomingCount = 0;
                Map<String, Object> nextMovie = null;

                for (Map<String, Object> p : parts) {
                    boolean released = Boolean.TRUE.equals(p.get("released"));
                    boolean watched = Boolean.TRUE.equals(p.get("watched"));
                    if (released) {
                        releasedTotal++;
                        if (watched) {
                            watchedCount++;
                        } else if (nextMovie == null) {
                            nextMovie = p;
                        }
                    } else {
                        upcomingCount++;
                        if (watched) watchedCount++;
                    }
                }

                // Only include real sagas (2+ released parts, or 2+ total parts with at least 1 watched)
                if (releasedTotal < 2 || watchedCount == 0) continue;

                boolean completed = watchedCount >= releasedTotal;
                int pct = Math.min(100, (int) Math.round((watchedCount * 100.0) / releasedTotal));

                Map<String, Object> sagaDto = new LinkedHashMap<>();
                sagaDto.put("id", colId);
                sagaDto.put("name", colName);
                sagaDto.put("posterPath", col.get("poster_path") instanceof String s ? s : "");
                sagaDto.put("backdropPath", col.get("backdrop_path") instanceof String s ? s : "");
                sagaDto.put("watchedCount", watchedCount);
                sagaDto.put("totalCount", releasedTotal);
                sagaDto.put("upcomingCount", upcomingCount);
                sagaDto.put("completed", completed);
                sagaDto.put("pct", pct);
                sagaDto.put("nextMovie", nextMovie);
                sagaDto.put("parts", parts);
                sagas.add(sagaDto);
            }

            // Sort: in-progress closest to completion first, then completed sagas
            sagas.sort(Comparator
                .comparing((Map<String, Object> s) -> Boolean.TRUE.equals(s.get("completed")))
                .thenComparingInt(s -> -((Number) s.get("pct")).intValue())
                .thenComparingInt(s -> -((Number) s.get("watchedCount")).intValue())
                .thenComparing(s -> String.valueOf(s.get("name")), String.CASE_INSENSITIVE_ORDER));

            if (sagasCache.size() > 200) sagasCache.clear();
            sagasCache.put(cacheKey, new StatsCacheEntry<>(sagas, Instant.now().plus(USER_STATS_TTL)));
            return sagas;
        } finally {
            pool.shutdownNow();
        }
    }
}
