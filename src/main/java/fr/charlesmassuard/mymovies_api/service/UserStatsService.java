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
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class UserStatsService {

    private static final int MAX_WORKS_TO_ANALYZE = 60;
    private static final int MAX_CAST_PER_WORK = 8;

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
}
