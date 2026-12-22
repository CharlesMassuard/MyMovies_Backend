package fr.charlesmassuard.mymovies_api.service;

import fr.charlesmassuard.mymovies_api.exceptions.UserException;
import fr.charlesmassuard.mymovies_api.model.MovieWatchHistory;
import fr.charlesmassuard.mymovies_api.model.SerieWatchHistory;
import fr.charlesmassuard.mymovies_api.model.Status;
import fr.charlesmassuard.mymovies_api.model.User;
import fr.charlesmassuard.mymovies_api.model.UserMovie;
import fr.charlesmassuard.mymovies_api.model.UserSerie;
import fr.charlesmassuard.mymovies_api.model.UserWatchedEpisode;
import fr.charlesmassuard.mymovies_api.repository.UserMovieRepository;
import fr.charlesmassuard.mymovies_api.repository.UserRepository;
import fr.charlesmassuard.mymovies_api.repository.UserSerieRepository;
import fr.charlesmassuard.mymovies_api.repository.UserWatchedEpisodeRepository;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class PublicProfileService {

    private static final Pattern CODE_PATTERN = Pattern.compile("^[a-z0-9][a-z0-9_-]{2,29}$");
    private static final int USERNAME_COOLDOWN_DAYS = 30;

    private final UserRepository userRepository;
    private final UserMovieRepository userMovieRepository;
    private final UserSerieRepository userSerieRepository;
    private final UserWatchedEpisodeRepository watchedEpisodeRepository;
    private final UserSerieService userSerieService;
    private final UserTopService userTopService;
    private final UserService userService;
    private final FriendshipService friendshipService;
    private final I18nService i18n;

    public Map<String, Object> getProfileSettings(String userEmail) throws UserException {
        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));
        String code = userService.ensureProfileCode(user);
        return buildSettingsResponse(user, code);
    }

    public Map<String, Object> updateProfileSettings(String userEmail, Boolean publicProfile, String rawCode) throws UserException {
        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));

        if (rawCode != null && !rawCode.isBlank()) {
            String normalized = rawCode.trim().toLowerCase();
            if (normalized.startsWith("@")) normalized = normalized.substring(1).trim();
            if (!CODE_PATTERN.matcher(normalized).matches()) {
                throw new UserException("Le nom d'utilisateur doit contenir 3 à 30 caractères (lettres minuscules, chiffres, - ou _)");
            }
            String currentCode = user.getProfileCode() != null ? user.getProfileCode().toLowerCase() : "";
            if (!normalized.equals(currentCode)) {
                // Enforce 1 change per month maximum
                if (user.getProfileCodeUpdatedAt() != null) {
                    LocalDateTime nextAllowed = user.getProfileCodeUpdatedAt().plusDays(USERNAME_COOLDOWN_DAYS);
                    if (nextAllowed.isAfter(LocalDateTime.now())) {
                        String formattedDate = nextAllowed.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.FRENCH));
                        throw new UserException("Vous ne pouvez modifier votre nom d'utilisateur qu'une fois par mois (prochain changement le " + formattedDate + ")");
                    }
                }
                if (userRepository.existsByProfileCodeIgnoreCase(normalized)) {
                    throw new UserException("Ce nom d'utilisateur est déjà utilisé");
                }
                user.setProfileCode(normalized);
                user.setProfileCodeUpdatedAt(LocalDateTime.now());
            }
        } else {
            userService.ensureProfileCode(user);
        }

        if (publicProfile != null) {
            user.setPublicProfile(publicProfile);
        }
        userRepository.save(user);

        return buildSettingsResponse(user, user.getProfileCode());
    }

    private Map<String, Object> buildSettingsResponse(User user, String code) {
        LocalDateTime updatedAt = user.getProfileCodeUpdatedAt();
        LocalDateTime nextAllowed = updatedAt != null ? updatedAt.plusDays(USERNAME_COOLDOWN_DAYS) : null;
        boolean canChange = nextAllowed == null || !nextAllowed.isAfter(LocalDateTime.now());

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("publicProfile", Boolean.TRUE.equals(user.getPublicProfile()));
        res.put("profileCode", code);
        res.put("username", code);
        res.put("usernameUpdatedAt", updatedAt);
        res.put("nextUsernameChangeAt", canChange ? null : nextAllowed);
        res.put("canChangeUsername", canChange);
        return res;
    }

    private static boolean isValidDate(LocalDateTime dt) {
        return dt != null && dt.getYear() > 1970;
    }

    private static LocalDateTime maxDate(LocalDateTime a, LocalDateTime b) {
        if (!isValidDate(a)) return isValidDate(b) ? b : null;
        if (!isValidDate(b)) return a;
        return b.isAfter(a) ? b : a;
    }

    public Map<String, Object> getPublicProfile(String rawCode, String viewerEmail) throws UserException {
        String code = rawCode == null ? "" : rawCode.trim();
        if (code.startsWith("@")) code = code.substring(1).trim();

        User target = userRepository.findByProfileCodeIgnoreCase(code).orElse(null);
        if (target == null) {
            return null;
        }

        User viewer = (viewerEmail != null && !viewerEmail.isBlank())
            ? userRepository.findByMail(viewerEmail).orElse(null)
            : null;

        boolean isOwner = viewer != null && viewer.getId().equals(target.getId());
        boolean isFriend = viewer != null && !isOwner && friendshipService.areFriends(viewer.getId(), target.getId());
        boolean isPublic = Boolean.TRUE.equals(target.getPublicProfile());

        // Strict privacy: accessible only if public, own profile, or accepted friend
        if (!isPublic && !isOwner && !isFriend) {
            return null;
        }

        List<UserMovie> userMovies = userMovieRepository.findAllByUserId(target.getId());
        List<UserSerie> userSeries = userSerieRepository.findAllByUserId(target.getId());
        userSerieService.ensureSeriesDurations(userSeries.stream().map(UserSerie::getSerie).toList());

        Map<Integer, Map<Integer, Integer>> watchedBySerieAndSeason = new HashMap<>();
        for (UserWatchedEpisode ep : watchedEpisodeRepository.findAllByUserId(target.getId())) {
            watchedBySerieAndSeason
                .computeIfAbsent(ep.getSerieId(), k -> new HashMap<>())
                .merge(ep.getSeasonNumber(), 1, Integer::sum);
        }

        long totalMinutes = 0;
        long moviesMinutes = 0;
        long seriesMinutes = 0;
        int totalWatchings = 0;
        int moviesWatched = 0;
        int seriesWatched = 0;
        int ratedCount = 0;
        double ratingSum = 0;
        int[] ratingBuckets = new int[10];

        List<Map<String, Object>> recentRated = new ArrayList<>();

        for (UserMovie um : userMovies) {
            if (um.getMovie() == null) continue;
            if (um.getStatus() == Status.WATCHED) {
                moviesWatched++;
                int dur = um.getMovie().getDuration();
                int watches = 1 + (um.getWatchHistories() != null ? um.getWatchHistories().size() : 0);
                totalWatchings += watches;
                long mins = (long) dur * watches;
                totalMinutes += mins;
                moviesMinutes += mins;
            }

            // Resolve latest watch date & latest rating/comment across main watch + rewatches
            LocalDateTime latestDate = maxDate(um.getDateViewed(), um.getDateAdded());
            int latestRating = um.getRating();
            String latestComment = um.getCommentaire() != null && !"NO_COMMENT".equals(um.getCommentaire()) ? um.getCommentaire() : "";
            LocalDateTime bestRatingDate = um.getRating() > 0 ? maxDate(um.getDateViewed(), um.getDateAdded()) : null;

            if (um.getWatchHistories() != null) {
                for (MovieWatchHistory h : um.getWatchHistories()) {
                    if (isValidDate(h.getDateViewed())) {
                        latestDate = maxDate(latestDate, h.getDateViewed());
                        if (h.getRating() > 0 && (bestRatingDate == null || h.getDateViewed().isAfter(bestRatingDate))) {
                            bestRatingDate = h.getDateViewed();
                            latestRating = h.getRating();
                            if (h.getCommentaire() != null && !h.getCommentaire().isBlank() && !"NO_COMMENT".equals(h.getCommentaire())) {
                                latestComment = h.getCommentaire();
                            }
                        }
                    } else if (latestRating <= 0 && h.getRating() > 0) {
                        latestRating = h.getRating();
                    }
                }
            }

            if (latestRating > 0) {
                ratedCount++;
                ratingSum += latestRating;
                if (latestRating >= 1 && latestRating <= 10) {
                    ratingBuckets[latestRating - 1]++;
                }
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("mediaType", "movie");
                entry.put("mediaId", um.getMovie().getId());
                entry.put("title", um.getMovie().getTitle());
                entry.put("posterPath", um.getMovie().getPosterUrl());
                entry.put("rating", latestRating);
                entry.put("comment", latestComment);
                entry.put("date", latestDate != null ? latestDate : LocalDateTime.MIN);
                recentRated.add(entry);
            }
        }

        for (UserSerie us : userSeries) {
            if (us.getSerie() == null) continue;
            if (us.getStatus() == Status.WATCHED) {
                seriesWatched++;
                int dur = userSerieService.computeEffectiveSerieMinutes(us, watchedBySerieAndSeason.get(us.getSerie().getId()));
                int watches = 1 + (us.getWatchHistories() != null ? us.getWatchHistories().size() : 0);
                totalWatchings += watches;
                long mins = (long) dur * watches;
                totalMinutes += mins;
                seriesMinutes += mins;
            } else if (us.getStatus() == Status.WATCHING) {
                int partial = userSerieService.computeEffectiveSerieMinutes(us, watchedBySerieAndSeason.get(us.getSerie().getId()));
                totalMinutes += partial;
                seriesMinutes += partial;
            }

            LocalDateTime latestDate = maxDate(us.getDateViewed(), us.getDateAdded());
            int latestRating = us.getRating();
            String latestComment = us.getCommentaire() != null && !"NO_COMMENT".equals(us.getCommentaire()) ? us.getCommentaire() : "";
            LocalDateTime bestRatingDate = us.getRating() > 0 ? maxDate(us.getDateViewed(), us.getDateAdded()) : null;

            if (us.getWatchHistories() != null) {
                for (SerieWatchHistory h : us.getWatchHistories()) {
                    if (isValidDate(h.getDateViewed())) {
                        latestDate = maxDate(latestDate, h.getDateViewed());
                        if (h.getRating() > 0 && (bestRatingDate == null || h.getDateViewed().isAfter(bestRatingDate))) {
                            bestRatingDate = h.getDateViewed();
                            latestRating = h.getRating();
                            if (h.getCommentaire() != null && !h.getCommentaire().isBlank() && !"NO_COMMENT".equals(h.getCommentaire())) {
                                latestComment = h.getCommentaire();
                            }
                        }
                    } else if (latestRating <= 0 && h.getRating() > 0) {
                        latestRating = h.getRating();
                    }
                }
            }

            if (latestRating > 0) {
                ratedCount++;
                ratingSum += latestRating;
                if (latestRating >= 1 && latestRating <= 10) {
                    ratingBuckets[latestRating - 1]++;
                }
                Map<String, Object> entry = new LinkedHashMap<>();
                entry.put("mediaType", "serie");
                entry.put("mediaId", us.getSerie().getId());
                entry.put("title", us.getSerie().getTitle());
                entry.put("posterPath", us.getSerie().getPosterUrl());
                entry.put("rating", latestRating);
                entry.put("comment", latestComment);
                entry.put("date", latestDate != null ? latestDate : LocalDateTime.MIN);
                recentRated.add(entry);
            }
        }

        recentRated.sort(Comparator.comparing(
            (Map<String, Object> m) -> m.get("date") instanceof LocalDateTime dt ? dt : LocalDateTime.MIN,
            Comparator.reverseOrder()
        ));

        Map<String, List<Map<String, Object>>> tops = userTopService.getAllTops(target.getMail());

        List<Map<String, Object>> ratingDist = new ArrayList<>();
        int maxBucket = 0;
        for (int b : ratingBuckets) if (b > maxBucket) maxBucket = b;
        for (int i = 0; i < 10; i++) {
            Map<String, Object> b = new LinkedHashMap<>();
            b.put("score", i + 1);
            b.put("count", ratingBuckets[i]);
            b.put("heightPct", maxBucket > 0 ? Math.round((ratingBuckets[i] * 100.0f) / maxBucket) : 0);
            b.put("isPeak", maxBucket > 0 && ratingBuckets[i] == maxBucket);
            ratingDist.add(b);
        }

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("totalMinutes", totalMinutes);
        stats.put("moviesMinutes", moviesMinutes);
        stats.put("seriesMinutes", seriesMinutes);
        stats.put("totalWatchings", totalWatchings);
        stats.put("moviesWatched", moviesWatched);
        stats.put("seriesWatched", seriesWatched);
        stats.put("ratedCount", ratedCount);
        stats.put("avgRating", ratedCount > 0 ? Math.round((ratingSum / ratedCount) * 10.0) / 10.0 : 0);
        stats.put("ratingDistribution", ratingDist);

        String resolvedCode = userService.ensureProfileCode(target);
        Map<String, Object> profile = new LinkedHashMap<>();
        profile.put("pseudo", target.getPseudo());
        profile.put("profileCode", resolvedCode);
        profile.put("username", resolvedCode);
        profile.put("publicProfile", isPublic);
        profile.put("memberSince", target.getRegistrationDate());
        profile.put("isOwner", isOwner);
        profile.put("relationStatus", viewer != null ? friendshipService.getRelationStatus(viewer.getId(), target.getId()) : "GUEST");
        profile.put("friendshipId", viewer != null && !isOwner ? friendshipService.getFriendshipIdBetween(viewer.getId(), target.getId()) : null);
        profile.put("compatibility", viewer != null && !isOwner ? friendshipService.computeCompatibilityBetweenUsers(viewer.getId(), target.getId()) : null);
        profile.put("stats", stats);
        profile.put("tops", tops);
        profile.put("recentRatings", recentRated.size() > 12 ? recentRated.subList(0, 12) : recentRated);
        return profile;
    }
}
