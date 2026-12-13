package fr.charlesmassuard.mymovies_api.service;

import fr.charlesmassuard.mymovies_api.dto.NotificationDTO;
import fr.charlesmassuard.mymovies_api.exceptions.UserException;
import fr.charlesmassuard.mymovies_api.model.SerieWatchHistory;
import fr.charlesmassuard.mymovies_api.model.Status;
import fr.charlesmassuard.mymovies_api.model.User;
import fr.charlesmassuard.mymovies_api.model.UserFavoritePerson;
import fr.charlesmassuard.mymovies_api.model.UserFriendship;
import fr.charlesmassuard.mymovies_api.model.UserMovie;
import fr.charlesmassuard.mymovies_api.model.UserNotificationState;
import fr.charlesmassuard.mymovies_api.model.UserSerie;
import fr.charlesmassuard.mymovies_api.repository.UserFavoritePersonRepository;
import fr.charlesmassuard.mymovies_api.repository.UserFriendshipRepository;
import fr.charlesmassuard.mymovies_api.repository.UserMovieRepository;
import fr.charlesmassuard.mymovies_api.repository.UserNotificationStateRepository;
import fr.charlesmassuard.mymovies_api.repository.UserRepository;
import fr.charlesmassuard.mymovies_api.repository.UserSerieRepository;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class NotificationService {

    private final UserRepository userRepository;
    private final UserMovieRepository userMovieRepository;
    private final UserSerieRepository userSerieRepository;
    private final UserFavoritePersonRepository favoritePersonRepository;
    private final UserNotificationStateRepository notificationStateRepository;
    private final UserFriendshipRepository userFriendshipRepository;
    private final UserService userService;
    private final TmdbService tmdbService;
    private final I18nService i18n;

    public void markAsRead(String userEmail, List<String> notificationIds) throws UserException {
        if (notificationIds == null || notificationIds.isEmpty()) return;
        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));

        for (String key : notificationIds) {
            if (key == null || key.isBlank()) continue;
            UserNotificationState state = notificationStateRepository
                .findByUserIdAndNotificationKey(user.getId(), key)
                .orElseGet(() -> UserNotificationState.builder()
                    .user(user)
                    .notificationKey(key)
                    .read(true)
                    .dismissed(false)
                    .updatedAt(LocalDateTime.now())
                    .build());
            state.setRead(true);
            state.setUpdatedAt(LocalDateTime.now());
            notificationStateRepository.save(state);
        }
    }

    public void dismiss(String userEmail, List<String> notificationIds) throws UserException {
        if (notificationIds == null || notificationIds.isEmpty()) return;
        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));

        for (String key : notificationIds) {
            if (key == null || key.isBlank()) continue;
            UserNotificationState state = notificationStateRepository
                .findByUserIdAndNotificationKey(user.getId(), key)
                .orElseGet(() -> UserNotificationState.builder()
                    .user(user)
                    .notificationKey(key)
                    .read(true)
                    .dismissed(true)
                    .updatedAt(LocalDateTime.now())
                    .build());
            state.setRead(true);
            state.setDismissed(true);
            state.setUpdatedAt(LocalDateTime.now());
            notificationStateRepository.save(state);
        }
    }

    public List<NotificationDTO> getUserNotifications(String userEmail) throws UserException {
        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));

        List<NotificationDTO> notifications = new ArrayList<>();
        LocalDate today = LocalDate.now();
        LocalDate recentCutoff = today.minusDays(45);

        // 1. Check User Series (WATCHED -> new ep/season; TO_WATCH -> released/date update; WATCHING -> recent ep/status)
        List<UserSerie> userSeries = userSerieRepository.findAllByUserId(user.getId());
        for (UserSerie us : userSeries) {
            try {
                int serieId = us.getSerie().getId();
                Map<String, Object> details = tmdbService.getSerieDetailsMap(serieId);
                if (details == null) continue;

                String name = details.get("name") instanceof String s ? s : us.getSerie().getTitle();
                String poster = details.get("poster_path") instanceof String s ? s : us.getSerie().getPosterUrl();
                String firstAirStr = details.get("first_air_date") instanceof String s ? s : null;
                LocalDate firstAir = (firstAirStr != null && !firstAirStr.isBlank()) ? LocalDate.parse(firstAirStr) : null;

                if (us.getStatus() == Status.WATCHED) {
                    processWatchedSerie(us, details, serieId, name, poster, today, notifications);
                } else if (us.getStatus() == Status.TO_WATCH) {
                    LocalDate storedDate = us.getSerie().getReleaseDate();
                    if (firstAir != null && !firstAir.isAfter(today) && !firstAir.isBefore(recentCutoff)) {
                        notifications.add(NotificationDTO.builder()
                            .id("serie-released-" + serieId + "-" + firstAir)
                            .type("WORK_RELEASED")
                            .title(name)
                            .subtitle(firstAir.toString())
                            .mediaType("serie")
                            .mediaId(serieId)
                            .posterPath(poster)
                            .date(firstAir.toString())
                            .showInWatchlist(true)
                            .build());
                    } else if (firstAir != null && (storedDate == null || !storedDate.equals(firstAir))) {
                        notifications.add(NotificationDTO.builder()
                            .id("serie-date-update-" + serieId + "-" + firstAir)
                            .type("MEDIA_UPDATE")
                            .title(name)
                            .subtitle(firstAir.toString())
                            .mediaType("serie")
                            .mediaId(serieId)
                            .posterPath(poster)
                            .date(firstAir.toString())
                            .showInWatchlist(false)
                            .build());
                    }
                } else if (us.getStatus() == Status.WATCHING) {
                    if (details.get("last_episode_to_air") instanceof Map<?, ?> lastEp
                        && lastEp.get("air_date") instanceof String airStr && !airStr.isBlank()) {
                        LocalDate airDate = LocalDate.parse(airStr);
                        if (!airDate.isAfter(today) && !airDate.isBefore(today.minusDays(30))) {
                            int sNum = lastEp.get("season_number") instanceof Number n ? n.intValue() : 0;
                            int eNum = lastEp.get("episode_number") instanceof Number n ? n.intValue() : 0;
                            String code = String.format("S%02dE%02d", sNum, eNum);
                            notifications.add(NotificationDTO.builder()
                                .id("serie-watching-ep-" + serieId + "-" + code)
                                .type("MEDIA_UPDATE")
                                .title(name)
                                .subtitle(code)
                                .episodeCode(code)
                                .mediaType("serie")
                                .mediaId(serieId)
                                .posterPath(poster)
                                .date(airStr)
                                .showInWatchlist(false)
                                .build());
                        }
                    }
                }
            } catch (Exception ignored) {
                // Skip individual failures
            }
        }

        // 2. Check User Movies (TO_WATCH -> released or date update; WATCHING -> date update)
        List<UserMovie> userMovies = userMovieRepository.findAllByUserId(user.getId());
        for (UserMovie um : userMovies) {
            if (um.getStatus() != Status.TO_WATCH && um.getStatus() != Status.WATCHING) continue;
            try {
                int movieId = um.getMovie().getId();
                Map<String, Object> details = tmdbService.getMovieDetailsMap(movieId);
                if (details == null) continue;

                String title = details.get("title") instanceof String s ? s : um.getMovie().getTitle();
                String poster = details.get("poster_path") instanceof String s ? s : um.getMovie().getPosterUrl();
                String relStr = details.get("release_date") instanceof String s ? s : null;
                LocalDate relDate = (relStr != null && !relStr.isBlank()) ? LocalDate.parse(relStr) : null;
                LocalDate storedDate = um.getMovie().getReleaseDate();

                if (um.getStatus() == Status.TO_WATCH && relDate != null && !relDate.isAfter(today) && !relDate.isBefore(recentCutoff)) {
                    notifications.add(NotificationDTO.builder()
                        .id("movie-released-" + movieId + "-" + relDate)
                        .type("WORK_RELEASED")
                        .title(title)
                        .subtitle(relDate.toString())
                        .mediaType("movie")
                        .mediaId(movieId)
                        .posterPath(poster)
                        .date(relDate.toString())
                        .showInWatchlist(true)
                        .build());
                } else if (relDate != null && (storedDate == null || !storedDate.equals(relDate))) {
                    notifications.add(NotificationDTO.builder()
                        .id("movie-date-update-" + movieId + "-" + relDate)
                        .type("MEDIA_UPDATE")
                        .title(title)
                        .subtitle(relDate.toString())
                        .mediaType("movie")
                        .mediaId(movieId)
                        .posterPath(poster)
                        .date(relDate.toString())
                        .showInWatchlist(false)
                        .build());
                }
            } catch (Exception ignored) {
                // Skip
            }
        }

        // 3. Check Favorite People (recent releases -> watchlist + notif; upcoming -> notif only)
        List<UserFavoritePerson> favPeople = favoritePersonRepository.findAllByUserId(user.getId());
        for (UserFavoritePerson fp : favPeople) {
            try {
                Map<String, Object> credits = tmdbService.getPersonCreditsMap(fp.getPersonId());
                if (credits == null) continue;

                List<Map<?, ?>> combined = new ArrayList<>();
                if (credits.get("cast") instanceof List<?> castList) {
                    for (Object o : castList) if (o instanceof Map<?, ?> m) combined.add(m);
                }
                if (credits.get("crew") instanceof List<?> crewList) {
                    for (Object o : crewList) if (o instanceof Map<?, ?> m) combined.add(m);
                }

                // Sort person's credits by popularity descending and cap upcoming items to avoid noise
                combined.sort(Comparator.comparingDouble((Map<?, ?> m) -> {
                    Object p = m.get("popularity");
                    return p instanceof Number n ? n.doubleValue() : 0.0;
                }).reversed());

                Set<String> seen = new HashSet<>();
                int upcomingCountForPerson = 0;
                for (Map<?, ?> item : combined) {
                    String mediaType = "tv".equals(item.get("media_type")) ? "serie" : "movie";
                    int mediaId = item.get("id") instanceof Number n ? n.intValue() : 0;
                    if (mediaId == 0 || !seen.add(mediaType + "-" + mediaId)) continue;

                    String dateStr = "serie".equals(mediaType)
                        ? (item.get("first_air_date") instanceof String s ? s : null)
                        : (item.get("release_date") instanceof String s ? s : null);
                    if (dateStr == null || dateStr.isBlank()) continue;

                    LocalDate workDate;
                    try {
                        workDate = LocalDate.parse(dateStr);
                    } catch (Exception e) {
                        continue;
                    }

                    String workTitle = "serie".equals(mediaType)
                        ? (item.get("name") instanceof String s ? s : "")
                        : (item.get("title") instanceof String s ? s : "");
                    String poster = item.get("poster_path") instanceof String s ? s : null;

                    if (!workDate.isAfter(today) && !workDate.isBefore(recentCutoff)) {
                        notifications.add(NotificationDTO.builder()
                            .id("fav-rel-" + fp.getPersonId() + "-" + mediaType + "-" + mediaId)
                            .type("FAVORITE_PERSON_RELEASE")
                            .title(workTitle)
                            .subtitle(fp.getPersonName())
                            .mediaType(mediaType)
                            .mediaId(mediaId)
                            .personId(fp.getPersonId())
                            .personName(fp.getPersonName())
                            .posterPath(poster)
                            .date(dateStr)
                            .showInWatchlist(true)
                            .build());
                    } else if (upcomingCountForPerson < 2 && workDate.isAfter(today) && !workDate.isAfter(today.plusDays(180))) {
                        upcomingCountForPerson++;
                        notifications.add(NotificationDTO.builder()
                            .id("fav-up-" + fp.getPersonId() + "-" + mediaType + "-" + mediaId)
                            .type("FAVORITE_PERSON_UPCOMING")
                            .title(workTitle)
                            .subtitle(fp.getPersonName())
                            .mediaType(mediaType)
                            .mediaId(mediaId)
                            .personId(fp.getPersonId())
                            .personName(fp.getPersonName())
                            .posterPath(poster)
                            .date(dateStr)
                            .showInWatchlist(false)
                            .build());
                    }
                }
            } catch (Exception ignored) {
                // Skip
            }
        }

        // 4. Friend requests received (PENDING) & friend requests accepted (for requester)
        try {
            List<UserFriendship> incomingReqs = userFriendshipRepository.findIncomingPending(user.getId());
            for (UserFriendship f : incomingReqs) {
                User requester = f.getRequester();
                if (requester == null) continue;
                String handle = userService.ensureProfileCode(requester);
                String dateStr = f.getCreatedAt() != null ? f.getCreatedAt().toLocalDate().toString() : today.toString();
                notifications.add(NotificationDTO.builder()
                    .id("friend-req-" + f.getId())
                    .type("FRIEND_REQUEST")
                    .title(requester.getPseudo())
                    .subtitle("@" + handle)
                    .profileCode(handle)
                    .friendshipId(f.getId())
                    .date(dateStr)
                    .showInWatchlist(false)
                    .build());
            }

            LocalDate friendAcceptCutoff = today.minusDays(30);
            List<UserFriendship> acceptedFriends = userFriendshipRepository.findAllByUserIdAndStatus(user.getId(), "ACCEPTED");
            for (UserFriendship f : acceptedFriends) {
                // Only notify the person who sent the request
                if (f.getRequester() == null || !f.getRequester().getId().equals(user.getId())) continue;
                if (f.getAddressee() == null) continue;
                LocalDate acceptedDate = f.getAcceptedAt() != null
                    ? f.getAcceptedAt().toLocalDate()
                    : (f.getCreatedAt() != null ? f.getCreatedAt().toLocalDate() : null);
                if (acceptedDate == null || acceptedDate.isBefore(friendAcceptCutoff)) continue;

                User addressee = f.getAddressee();
                String handle = userService.ensureProfileCode(addressee);
                notifications.add(NotificationDTO.builder()
                    .id("friend-acc-" + f.getId())
                    .type("FRIEND_ACCEPTED")
                    .title(addressee.getPseudo())
                    .subtitle("@" + handle)
                    .profileCode(handle)
                    .friendshipId(f.getId())
                    .date(acceptedDate.toString())
                    .showInWatchlist(false)
                    .build());
            }
        } catch (Exception ignored) {
            // Skip friend notifications on error
        }

        // Load persisted read/dismissed states from DB (synced across all devices!)
        Map<String, UserNotificationState> stateMap = new HashMap<>();
        for (UserNotificationState st : notificationStateRepository.findAllByUserId(user.getId())) {
            stateMap.put(st.getNotificationKey(), st);
        }

        // Filter out dismissed and attach read state
        List<NotificationDTO> visible = new ArrayList<>();
        for (NotificationDTO dto : notifications) {
            UserNotificationState st = stateMap.get(dto.getId());
            if (st != null && st.isDismissed()) continue;
            dto.setRead(st != null && st.isRead());
            visible.add(dto);
        }

        // Sort: unread first, then friend notifications & watchlist-worthy, then newest date
        visible.sort(Comparator
            .comparing(NotificationDTO::isRead)
            .thenComparing(n -> !("FRIEND_REQUEST".equals(n.getType()) || "FRIEND_ACCEPTED".equals(n.getType())))
            .thenComparing(Comparator.comparing(NotificationDTO::isShowInWatchlist).reversed())
            .thenComparing(n -> n.getDate() != null ? n.getDate() : "", Comparator.reverseOrder()));

        return visible.stream().limit(40).toList();
    }

    private void processWatchedSerie(
        UserSerie us,
        Map<String, Object> details,
        int serieId,
        String name,
        String poster,
        LocalDate today,
        List<NotificationDTO> notifications
    ) {
        LocalDate referenceDate = resolveEffectiveWatchedDate(us);
        if (referenceDate == null) return;

        LocalDate latestDate = null;
        String code = null;
        boolean isNewSeason = false;

        if (details.get("last_episode_to_air") instanceof Map<?, ?> lastEp
            && lastEp.get("air_date") instanceof String airDateStr && !airDateStr.isBlank()) {
            LocalDate airDate = LocalDate.parse(airDateStr);
            if (airDate.isAfter(referenceDate) && !airDate.isAfter(today)) {
                int seasonNum = lastEp.get("season_number") instanceof Number n ? n.intValue() : 0;
                int epNum = lastEp.get("episode_number") instanceof Number n ? n.intValue() : 0;
                latestDate = airDate;
                code = String.format("S%02dE%02d", seasonNum, epNum);

                if (details.get("seasons") instanceof List<?> seasons) {
                    for (Object sObj : seasons) {
                        if (sObj instanceof Map<?, ?> sMap) {
                            int sNum = sMap.get("season_number") instanceof Number n ? n.intValue() : -1;
                            if (sNum == seasonNum && sMap.get("air_date") instanceof String sAir && !sAir.isBlank()) {
                                if (LocalDate.parse(sAir).isAfter(referenceDate)) {
                                    isNewSeason = true;
                                }
                                break;
                            }
                        }
                    }
                }
            }
        }

        // Fallback: detect a newly aired season even if TMDB's last_episode_to_air hasn't caught up yet
        if (latestDate == null && details.get("seasons") instanceof List<?> seasons) {
            int newestSeasonNum = -1;
            LocalDate newestSeasonAir = null;
            for (Object sObj : seasons) {
                if (!(sObj instanceof Map<?, ?> sMap)) continue;
                int sNum = sMap.get("season_number") instanceof Number n ? n.intValue() : 0;
                if (sNum <= 0) continue;
                if (sMap.get("air_date") instanceof String sAir && !sAir.isBlank()) {
                    LocalDate seasonAirDate = LocalDate.parse(sAir);
                    if (seasonAirDate.isAfter(referenceDate) && !seasonAirDate.isAfter(today)
                        && (newestSeasonAir == null || seasonAirDate.isAfter(newestSeasonAir))) {
                        newestSeasonAir = seasonAirDate;
                        newestSeasonNum = sNum;
                    }
                }
            }
            if (newestSeasonAir != null) {
                latestDate = newestSeasonAir;
                code = String.format("S%02d", newestSeasonNum);
                isNewSeason = true;
            }
        }

        if (latestDate != null) {
            notifications.add(NotificationDTO.builder()
                .id("serie-new-" + serieId + "-" + code)
                .type(isNewSeason ? "NEW_SEASON" : "NEW_EPISODE")
                .title(name)
                .subtitle(code)
                .episodeCode(code)
                .mediaType("serie")
                .mediaId(serieId)
                .posterPath(poster)
                .date(latestDate.toString())
                .showInWatchlist(true)
                .build());
        }
    }

    private LocalDate resolveEffectiveWatchedDate(UserSerie us) {
        LocalDate best = null;
        if (us.getDateViewed() != null && us.getDateViewed().getYear() > 1970) {
            best = us.getDateViewed().toLocalDate();
        }
        if (us.getWatchHistories() != null) {
            for (SerieWatchHistory h : us.getWatchHistories()) {
                if (h.getDateViewed() != null && h.getDateViewed().getYear() > 1970) {
                    LocalDate d = h.getDateViewed().toLocalDate();
                    if (best == null || d.isAfter(best)) {
                        best = d;
                    }
                }
            }
        }
        if (best == null && us.getDateAdded() != null && us.getDateAdded().getYear() > 1970) {
            best = us.getDateAdded().toLocalDate();
        }
        return best;
    }
}
