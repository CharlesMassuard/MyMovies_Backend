package fr.charlesmassuard.mymovies_api.service;

import org.springframework.stereotype.Service;

import fr.charlesmassuard.mymovies_api.dto.SerieDTO;
import fr.charlesmassuard.mymovies_api.dto.UserSerieResponseDTO;
import fr.charlesmassuard.mymovies_api.exceptions.UserException;
import fr.charlesmassuard.mymovies_api.model.Serie;
import fr.charlesmassuard.mymovies_api.model.Status;
import fr.charlesmassuard.mymovies_api.model.User;
import fr.charlesmassuard.mymovies_api.model.UserMovie;
import fr.charlesmassuard.mymovies_api.model.UserSerie;
import fr.charlesmassuard.mymovies_api.model.UserWatchedEpisode;
import fr.charlesmassuard.mymovies_api.repository.SerieRepository;
import fr.charlesmassuard.mymovies_api.repository.UserSerieRepository;
import fr.charlesmassuard.mymovies_api.repository.UserRepository;
import fr.charlesmassuard.mymovies_api.repository.UserWatchedEpisodeRepository;
import lombok.RequiredArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import fr.charlesmassuard.mymovies_api.dto.WatchHistoryDTO;
import fr.charlesmassuard.mymovies_api.model.SerieWatchHistory;
import java.util.ArrayList;
import java.util.Comparator;

@Service
@RequiredArgsConstructor
public class UserSerieService {

    private final UserSerieRepository userSerieRepository;
    private final UserRepository userRepository;
    private final SerieRepository serieRepository;
    private final UserWatchedEpisodeRepository watchedEpisodeRepository;
    private final TmdbService tmdbService;
    private final I18nService i18n;
    private static final String UNDEFINED = "UNDEFINED";

    public void addToWatchlist(String userEmail, int serieId) throws UserException {
        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));
        
        Serie serie = getOrCreateSerie(serieId);
        
        UserSerie userSerie = userSerieRepository.findByUserIdAndSerieId(user.getId(), serieId)
            .orElseGet(() -> UserSerie.builder()
                .user(user)
                .serie(serie)
                .dateAdded(LocalDateTime.now())
                .build());

        userSerie.setStatus(Status.TO_WATCH);
        userSerieRepository.save(userSerie);
    }

    public void rateUserSerie(String userEmail, int serieId, int rating, String comment) throws UserException {
        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));
        
        Serie serie = getOrCreateSerie(serieId);

        UserSerie userSerie = userSerieRepository.findByUserIdAndSerieId(user.getId(), serieId)
            .orElseGet(() -> UserSerie.builder()
                .user(user)
                .serie(serie)
                .status(Status.WATCHED)
                .dateAdded(LocalDateTime.now())
                .dateViewed(LocalDateTime.now())
                .build());
        
        Status previousStatus = userSerie.getStatus();
        userSerie.setRating(rating);
        userSerie.setCommentaire(comment);
        userSerie.setStatus(Status.WATCHED);
        
        if (userSerie.getDateViewed() == null || previousStatus != Status.WATCHED) {
            userSerie.setDateViewed(LocalDateTime.now());
        }
        userSerieRepository.save(userSerie);
        refreshSerieRuntimeAsyncSafe(serie);
    }

    private record SerieRuntimeInfo(int episodeRuntime, int totalEpisodes, int totalMinutes, String seasonsMeta) {}

    private SerieRuntimeInfo computeSerieRuntime(Map<String, Object> data) {
        if (data == null || data.isEmpty()) {
            return new SerieRuntimeInfo(45, 1, 45, "");
        }

        // 1. Resolve average single-episode runtime
        int epRuntime = 0;
        if (data.get("episode_run_time") instanceof List<?> runtimes && !runtimes.isEmpty()) {
            int sum = 0;
            int count = 0;
            for (Object r : runtimes) {
                if (r instanceof Number n && n.intValue() > 0) {
                    sum += n.intValue();
                    count++;
                }
            }
            if (count > 0) epRuntime = Math.round((float) sum / count);
        }
        if (epRuntime <= 0 && data.get("last_episode_to_air") instanceof Map<?, ?> lastEp) {
            if (lastEp.get("runtime") instanceof Number n && n.intValue() > 0) {
                epRuntime = n.intValue();
            }
        }
        if (epRuntime <= 0 && data.get("next_episode_to_air") instanceof Map<?, ?> nextEp) {
            if (nextEp.get("runtime") instanceof Number n && n.intValue() > 0) {
                epRuntime = n.intValue();
            }
        }
        if (epRuntime <= 0) {
            boolean isShortFormat = false;
            boolean hasDrama = false;
            if (data.get("genres") instanceof List<?> genres) {
                for (Object gObj : genres) {
                    if (gObj instanceof Map<?, ?> g && g.get("id") instanceof Number gid) {
                        int id = gid.intValue();
                        if (id == 16 || id == 35) isShortFormat = true;
                        if (id == 18) hasDrama = true;
                    }
                }
            }
            epRuntime = (isShortFormat && !hasDrama) ? 25 : 45;
        }

        // 2. Resolve seasons metadata + total aired episodes (excluding specials season 0 and strictly-future seasons)
        int totalEpisodes = 0;
        LocalDate today = LocalDate.now();
        StringBuilder metaBuilder = new StringBuilder();
        if (data.get("seasons") instanceof List<?> seasons && !seasons.isEmpty()) {
            for (Object sObj : seasons) {
                if (!(sObj instanceof Map<?, ?> s)) continue;
                int sNum = s.get("season_number") instanceof Number n ? n.intValue() : 0;
                if (sNum <= 0) continue;
                int epCount = s.get("episode_count") instanceof Number n ? n.intValue() : 0;
                if (epCount <= 0) continue;

                String airDateStr = s.get("air_date") instanceof String str ? str.trim() : "";
                boolean isFuture = false;
                if (!airDateStr.isEmpty()) {
                    try {
                        if (LocalDate.parse(airDateStr).isAfter(today)) isFuture = true;
                    } catch (Exception ignored) {
                        airDateStr = "";
                    }
                }
                if (!metaBuilder.isEmpty()) metaBuilder.append(';');
                metaBuilder.append(sNum).append(':').append(airDateStr).append(':').append(epCount);

                if (!isFuture) {
                    totalEpisodes += epCount;
                }
            }
        }
        if (totalEpisodes <= 0 && data.get("number_of_episodes") instanceof Number n && n.intValue() > 0) {
            totalEpisodes = n.intValue();
        }
        if (totalEpisodes <= 0) totalEpisodes = 1;

        return new SerieRuntimeInfo(epRuntime, totalEpisodes, epRuntime * totalEpisodes, metaBuilder.toString());
    }

    private void refreshSerieRuntimeAsyncSafe(Serie serie) {
        if (serie == null) return;
        try {
            Map<String, Object> data = tmdbService.getSerieDetailsMap(serie.getId(), i18n.tmdbLanguage());
            SerieRuntimeInfo info = computeSerieRuntime(data);
            serie.setEpisodeRuntime(info.episodeRuntime());
            serie.setTotalEpisodes(info.totalEpisodes());
            serie.setDuration(info.totalMinutes());
            serie.setSeasonsMeta(info.seasonsMeta());
            serieRepository.save(serie);
        } catch (Exception ignored) {}
    }

    public void ensureSeriesDurations(Collection<Serie> series) {
        if (series == null || series.isEmpty()) return;
        List<Serie> missing = series.stream()
            .filter(s -> s != null && (s.getTotalEpisodes() == null || s.getEpisodeRuntime() == null || s.getSeasonsMeta() == null))
            .distinct()
            .toList();
        if (missing.isEmpty()) return;

        String lang = i18n.tmdbLanguage();
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(6, missing.size()));
        try {
            List<CompletableFuture<Serie>> futures = missing.stream()
                .map(s -> CompletableFuture.supplyAsync(() -> {
                    try {
                        Map<String, Object> data = tmdbService.getSerieDetailsMap(s.getId(), lang);
                        SerieRuntimeInfo info = computeSerieRuntime(data);
                        s.setEpisodeRuntime(info.episodeRuntime());
                        s.setTotalEpisodes(info.totalEpisodes());
                        s.setDuration(info.totalMinutes());
                        s.setSeasonsMeta(info.seasonsMeta());
                        return s;
                    } catch (Exception ignored) {
                        return null;
                    }
                }, pool))
                .toList();

            List<Serie> toSave = new ArrayList<>();
            for (CompletableFuture<Serie> f : futures) {
                try {
                    Serie updated = f.get(8, TimeUnit.SECONDS);
                    if (updated != null) toSave.add(updated);
                } catch (Exception ignored) {}
            }
            if (!toSave.isEmpty()) {
                serieRepository.saveAll(toSave);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    /**
     * Computes watched duration (in minutes) for a UserSerie following the exact rules:
     * - WATCHING: only checked episodes count (watchedEpisodes * episodeRuntime).
     * - WATCHED: all aired seasons up to the user's effective watched date count in full,
     *   plus only checked episodes for any newer season released AFTER that watched date.
     * - Other statuses: 0.
     */
    public int computeEffectiveSerieMinutes(UserSerie us, Map<Integer, Integer> watchedBySeason) {
        if (us == null || us.getSerie() == null) return 0;
        Serie serie = us.getSerie();
        int epRuntime = serie.getEpisodeRuntime() != null && serie.getEpisodeRuntime() > 0 ? serie.getEpisodeRuntime() : 45;

        if (us.getStatus() == Status.WATCHING) {
            if (watchedBySeason == null || watchedBySeason.isEmpty()) return 0;
            int totalChecked = watchedBySeason.values().stream().mapToInt(Integer::intValue).sum();
            return totalChecked * epRuntime;
        }

        if (us.getStatus() != Status.WATCHED) {
            return 0;
        }

        LocalDate effectiveDate = resolveEffectiveWatchedDate(us);
        String meta = serie.getSeasonsMeta();
        if (meta == null || meta.isBlank()) {
            return serie.getDuration();
        }

        LocalDate today = LocalDate.now();
        int totalEpisodesCounted = 0;
        java.util.Set<Integer> seenSeasons = new java.util.HashSet<>();
        for (String token : meta.split(";")) {
            if (token.isBlank()) continue;
            String[] parts = token.split(":", -1);
            if (parts.length < 3) continue;
            int seasonNum;
            int epCount;
            try {
                seasonNum = Integer.parseInt(parts[0]);
                epCount = Integer.parseInt(parts[2]);
            } catch (NumberFormatException ignored) {
                continue;
            }
            if (seasonNum <= 0 || epCount <= 0) continue;
            seenSeasons.add(seasonNum);

            LocalDate airDate = null;
            if (!parts[1].isBlank()) {
                try {
                    airDate = LocalDate.parse(parts[1]);
                } catch (Exception ignored) {}
            }

            // Skip strictly unreleased seasons unless user manually checked episodes
            int checkedInSeason = watchedBySeason != null ? watchedBySeason.getOrDefault(seasonNum, 0) : 0;
            if (airDate != null && airDate.isAfter(today)) {
                totalEpisodesCounted += Math.min(checkedInSeason, epCount);
                continue;
            }

            // If season aired AFTER the user finished the series, only count checked episodes from this new season
            if (effectiveDate != null && airDate != null && airDate.isAfter(effectiveDate)) {
                totalEpisodesCounted += Math.min(checkedInSeason, epCount);
            } else {
                totalEpisodesCounted += epCount;
            }
        }

        // Also count checked episodes from any brand-new season not yet present in cached seasonsMeta
        if (watchedBySeason != null) {
            for (Map.Entry<Integer, Integer> entry : watchedBySeason.entrySet()) {
                if (entry.getKey() > 0 && !seenSeasons.contains(entry.getKey()) && entry.getValue() > 0) {
                    totalEpisodesCounted += entry.getValue();
                }
            }
        }

        if (totalEpisodesCounted <= 0) {
            return serie.getDuration();
        }
        return totalEpisodesCounted * epRuntime;
    }

    private Serie getOrCreateSerie(int serieId) {
        return serieRepository.findById(serieId)
            .map(existing -> {
                if (existing.getTotalEpisodes() == null || existing.getEpisodeRuntime() == null || existing.getSeasonsMeta() == null) {
                    ensureSeriesDurations(List.of(existing));
                }
                return existing;
            })
            .orElseGet(() -> {
                Map<String, Object> data = tmdbService.getSerieDetailsMap(serieId);
                
                String airDateStr = (String) data.get("first_air_date");
                LocalDate airDate = (airDateStr != null && !airDateStr.isBlank()) ? LocalDate.parse(airDateStr) : null;
                
                SerieRuntimeInfo info = computeSerieRuntime(data);

                Serie serieFromTmdb = Serie.builder()
                    .id(serieId)
                    .title((String) data.get("name"))
                    .releaseDate(airDate)
                    .resume((String) data.get("overview"))
                    .posterUrl((String) data.get("poster_path"))
                    .duration(info.totalMinutes())
                    .episodeRuntime(info.episodeRuntime())
                    .totalEpisodes(info.totalEpisodes())
                    .seasonsMeta(info.seasonsMeta())
                    .addedBDDate(LocalDateTime.now())
                    .rate(0)
                    .actors(new java.util.HashSet<>())
                    .directors(new java.util.HashSet<>())
                    .types(new java.util.HashSet<>())
                    .build();
                return serieRepository.save(serieFromTmdb);
            });
    }

    public String getUserSerieStatus(String userEmail, int serieId) throws UserException {
        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));
        return userSerieRepository.findByUserIdAndSerieId(user.getId(), serieId)
            .map(us -> us.getStatus().name())
            .orElse(UNDEFINED);
    }

    public String getUserSerieWatchedDate(String userEmail, int serieId) throws UserException {
        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));
        
        return userSerieRepository.findByUserIdAndSerieId(user.getId(), serieId)
            .map(us -> {
                LocalDateTime dateViewed = us.getDateViewed();
                LocalDate dateOnly = dateViewed != null ? dateViewed.toLocalDate() : null;
                return dateOnly != null ? dateOnly.toString() : "NOT_WATCHED_YET";
            })
            .orElse(UNDEFINED);
    }

    public Integer getUserSerieRating(String userEmail, int serieId) throws UserException {
        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));
            
        return userSerieRepository.findByUserIdAndSerieId(user.getId(), serieId)
            .map(UserSerie::getRating)
            .orElse(-1);
    }

    public String getUserSerieComment(String userEmail, int serieId) throws UserException {
        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));
        
        return userSerieRepository.findByUserIdAndSerieId(user.getId(), serieId)
            .map(us -> us.getCommentaire() != null ? us.getCommentaire() : "NO_COMMENT")
            .orElse(UNDEFINED);
    }

    public void updateUserSerieStatus(String userEmail, int serieId, String statusStr, String watchedAtStr) throws UserException {
        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));
        
        Status status;
        try {
            status = Status.valueOf(statusStr);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(i18n.get("error.invalidStatus"), e);
        }
        
        UserSerie userSerie = userSerieRepository.findByUserIdAndSerieId(user.getId(), serieId)
            .orElseThrow(() -> new UserException(i18n.get("error.seriesNotFound")));
        
        Status previousStatus = userSerie.getStatus();
        userSerie.setStatus(status);
        
        if(status == Status.WATCHED) {
            if (watchedAtStr != null && !watchedAtStr.isEmpty()) {
                LocalDate watchedAt = LocalDate.parse(watchedAtStr);
                
                // CORRECTION ICI : Si c'est aujourd'hui, on met l'heure exacte
                if (watchedAt.equals(LocalDate.now())) {
                    userSerie.setDateViewed(LocalDateTime.now());
                } else {
                    userSerie.setDateViewed(watchedAt.atTime(12, 0)); // Midi par défaut
                }
            } else if (userSerie.getDateViewed() == null || previousStatus != Status.WATCHED) {
                userSerie.setDateViewed(LocalDateTime.now());
            }
        } else {
            // Optionnel : Mettre à jour la date d'ajout si le statut passe à "En cours"
            userSerie.setDateAdded(LocalDateTime.now());
        }
        
        userSerieRepository.save(userSerie);
        if (status == Status.WATCHED) {
            refreshSerieRuntimeAsyncSafe(userSerie.getSerie());
        }
    }

    public void deleteUserSerieStatus(String userEmail, int serieId) throws UserException {
        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));
        
        UserSerie userSerie = userSerieRepository.findByUserIdAndSerieId(user.getId(), serieId)
            .orElseThrow(() -> new UserException(i18n.get("error.seriesNotFound")));
        
        userSerieRepository.delete(userSerie);
    }

    public List<UserSerieResponseDTO> getUserSeries(String userEmail) throws UserException {
        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));
        
        List<UserSerie> userSeries = userSerieRepository.findAllByUserId(user.getId());
        ensureSeriesDurations(userSeries.stream().map(UserSerie::getSerie).toList());

        Map<Integer, Map<Integer, Integer>> watchedBySerieAndSeason = new HashMap<>();
        Map<Integer, Integer> watchedEpCounts = new HashMap<>();
        for (UserWatchedEpisode ep : watchedEpisodeRepository.findAllByUserId(user.getId())) {
            watchedEpCounts.merge(ep.getSerieId(), 1, Integer::sum);
            watchedBySerieAndSeason
                .computeIfAbsent(ep.getSerieId(), k -> new HashMap<>())
                .merge(ep.getSeasonNumber(), 1, Integer::sum);
        }
        
        return userSeries.stream().map(us -> {
            Serie serie = us.getSerie();
            int effectiveDur = computeEffectiveSerieMinutes(us, watchedBySerieAndSeason.get(serie.getId()));
            SerieDTO serieDTO = SerieDTO.builder()
                .id(serie.getId())
                .title(serie.getTitle())
                .releaseDate(serie.getReleaseDate())
                .resume(serie.getResume())
                .posterUrl(serie.getPosterUrl())
                .duration(serie.getDuration())
                .episodeRuntime(serie.getEpisodeRuntime())
                .totalEpisodes(serie.getTotalEpisodes())
                .addedBDDate(serie.getAddedBDDate())
                .rate(serie.getRate())
                .build();
            List<WatchHistoryDTO> histories = us.getWatchHistories() == null
                ? List.of()
                : us.getWatchHistories().stream()
                    .map(h -> WatchHistoryDTO.builder()
                        .id(h.getId())
                        .dateViewed(h.getDateViewed())
                        .rating(h.getRating())
                        .comment(h.getCommentaire())
                        .isMain(false)
                        .build())
                    .toList();

            return UserSerieResponseDTO.builder()
                .rating(us.getRating())
                .status(us.getStatus())
                .serie(serieDTO)
                .dateAdded(us.getDateAdded())
                .dateViewed(us.getDateViewed())
                .watchedEpisodesCount(watchedEpCounts.getOrDefault(serie.getId(), 0))
                .effectiveDuration(effectiveDur)
                .watchHistories(histories)
                .build();
        }).toList();
    }

    public List<WatchHistoryDTO> getSerieWatchHistory(String userEmail, int serieId) throws UserException {
        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));
        
        UserSerie userSerie = userSerieRepository.findByUserIdAndSerieId(user.getId(), serieId)
            .orElseThrow(() -> new UserException(i18n.get("error.seriesNotFound")));

        List<WatchHistoryDTO> historyList = new ArrayList<>();

        //On ajoute le visionnage historique principal (celui déjà en base)
        if (userSerie.getStatus() == Status.WATCHED) {
            historyList.add(WatchHistoryDTO.builder()
                .dateViewed(userSerie.getDateViewed())
                .rating(userSerie.getRating())
                .comment(userSerie.getCommentaire())
                .isMain(true)
                .build());
        }

        //On ajoute les visionnages successifs
        if (userSerie.getWatchHistories() != null) {
            for (SerieWatchHistory history : userSerie.getWatchHistories()) {
                historyList.add(WatchHistoryDTO.builder()
                    .id(history.getId())
                    .dateViewed(history.getDateViewed())
                    .rating(history.getRating())
                    .comment(history.getCommentaire())
                    .isMain(false)
                    .build());
            }
        }

        //Tri par date décroissante (du plus récent au plus ancien)
        historyList.sort(Comparator.comparing(WatchHistoryDTO::getDateViewed, Comparator.nullsLast(Comparator.reverseOrder())));
        
        return historyList;
    }

    public void addSerieRewatch(String userEmail, int serieId, String dateViewedStr, int rating, String comment) throws UserException {
        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));
        
        UserSerie userSerie = userSerieRepository.findByUserIdAndSerieId(user.getId(), serieId)
            .orElseThrow(() -> new UserException(i18n.get("error.seriesNotFound")));

        LocalDateTime viewDate = LocalDateTime.now();
        if (dateViewedStr != null && !dateViewedStr.isEmpty()) {
            LocalDate parsed = LocalDate.parse(dateViewedStr);
            viewDate = parsed.equals(LocalDate.now()) ? LocalDateTime.now() : parsed.atTime(12, 0);
        }

        SerieWatchHistory newHistory = SerieWatchHistory.builder()
            .dateViewed(viewDate)
            .rating(rating)
            .commentaire(comment)
            .userSerie(userSerie)
            .build();

        if (userSerie.getWatchHistories() == null) {
            userSerie.setWatchHistories(new ArrayList<>());
        }
        userSerie.getWatchHistories().add(newHistory);
        
        userSerieRepository.save(userSerie);
        refreshSerieRuntimeAsyncSafe(userSerie.getSerie());
    }

    public void updateSerieRewatch(String userEmail, int serieId, int historyId, String dateViewedStr, int rating, String comment) throws UserException {
        if (rating < 1 || rating > 10) {
            throw new IllegalArgumentException(i18n.get("error.ratingRange"));
        }

        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));

        UserSerie userSerie = userSerieRepository.findByUserIdAndSerieId(user.getId(), serieId)
            .orElseThrow(() -> new UserException(i18n.get("error.seriesNotFound")));

        if (userSerie.getWatchHistories() == null) {
            throw new UserException(i18n.get("error.seriesNotFound"));
        }

        SerieWatchHistory target = userSerie.getWatchHistories().stream()
            .filter(h -> h.getId() == historyId)
            .findFirst()
            .orElseThrow(() -> new UserException(i18n.get("error.seriesNotFound")));

        if (dateViewedStr != null && !dateViewedStr.isEmpty()) {
            LocalDate parsed = LocalDate.parse(dateViewedStr);
            LocalDateTime viewDate = parsed.equals(LocalDate.now()) ? LocalDateTime.now() : parsed.atTime(12, 0);
            target.setDateViewed(viewDate);
        }
        target.setRating(rating);
        target.setCommentaire(comment);

        userSerieRepository.save(userSerie);
    }

    public void deleteSerieRewatch(String userEmail, int serieId, int historyId) throws UserException {
        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));
        
        UserSerie userSerie = userSerieRepository.findByUserIdAndSerieId(user.getId(), serieId)
            .orElseThrow(() -> new UserException(i18n.get("error.seriesNotFound")));

        if (userSerie.getWatchHistories() != null) {
            userSerie.getWatchHistories().removeIf(h -> h.getId() == historyId);
            userSerieRepository.save(userSerie);
        }
    }

    public List<Map<String, Object>> getSeriesWithNewEpisodes(String userEmail) throws UserException {
        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));

        List<UserSerie> watchedSeries = userSerieRepository.findAllByUserId(user.getId()).stream()
            .filter(us -> us.getStatus() == Status.WATCHED)
            .toList();

        List<Map<String, Object>> updates = new ArrayList<>();
        LocalDate today = LocalDate.now();

        for (UserSerie us : watchedSeries) {
            try {
                LocalDate referenceDate = resolveEffectiveWatchedDate(us);
                if (referenceDate == null) continue;

                Map<String, Object> details = tmdbService.getSerieDetailsMap(us.getSerie().getId());
                if (details == null) continue;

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
                                        LocalDate seasonAirDate = LocalDate.parse(sAir);
                                        if (seasonAirDate.isAfter(referenceDate)) {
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
                    updates.add(Map.of(
                        "serieId", us.getSerie().getId(),
                        "latestEpisodeCode", code,
                        "latestAirDate", latestDate.toString(),
                        "isNewSeason", isNewSeason
                    ));
                }
            } catch (Exception ignored) {
                // Skip if TMDB lookup fails
            }
        }
        return updates;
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
