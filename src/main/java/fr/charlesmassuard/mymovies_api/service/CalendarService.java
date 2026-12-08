package fr.charlesmassuard.mymovies_api.service;

import fr.charlesmassuard.mymovies_api.dto.CalendarEventDTO;
import fr.charlesmassuard.mymovies_api.exceptions.UserException;
import fr.charlesmassuard.mymovies_api.model.Status;
import fr.charlesmassuard.mymovies_api.model.User;
import fr.charlesmassuard.mymovies_api.model.UserFavoritePerson;
import fr.charlesmassuard.mymovies_api.model.UserMovie;
import fr.charlesmassuard.mymovies_api.model.UserSerie;
import fr.charlesmassuard.mymovies_api.repository.UserFavoritePersonRepository;
import fr.charlesmassuard.mymovies_api.repository.UserMovieRepository;
import fr.charlesmassuard.mymovies_api.repository.UserRepository;
import fr.charlesmassuard.mymovies_api.repository.UserSerieRepository;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class CalendarService {

    private final UserRepository userRepository;
    private final UserMovieRepository userMovieRepository;
    private final UserSerieRepository userSerieRepository;
    private final UserFavoritePersonRepository favoritePersonRepository;
    private final TmdbService tmdbService;
    private final I18nService i18n;

    public List<CalendarEventDTO> getUserCalendar(String userEmail) throws UserException {
        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));

        LocalDate today = LocalDate.now();
        LocalDate windowStart = today.minusMonths(2).withDayOfMonth(1);
        LocalDate windowEnd = today.plusMonths(6).withDayOfMonth(1).plusMonths(1).minusDays(1);

        List<CalendarEventDTO> events = new ArrayList<>();
        Map<String, CalendarEventDTO> workEventsByKey = new HashMap<>();

        // 1. Movies from user's watchlist / watching
        List<UserMovie> userMovies = userMovieRepository.findAllByUserId(user.getId());
        for (UserMovie um : userMovies) {
            if (um.getStatus() != Status.TO_WATCH && um.getStatus() != Status.WATCHING) continue;
            try {
                int movieId = um.getMovie().getId();
                Map<String, Object> details = tmdbService.getMovieDetailsMap(movieId);
                String title = details != null && details.get("title") instanceof String s ? s : um.getMovie().getTitle();
                String poster = details != null && details.get("poster_path") instanceof String s ? s : um.getMovie().getPosterUrl();
                LocalDate relDate = parseDate(details != null ? details.get("release_date") : null);
                if (relDate == null) relDate = um.getMovie().getReleaseDate();

                if (isInWindow(relDate, windowStart, windowEnd)) {
                    CalendarEventDTO dto = CalendarEventDTO.builder()
                        .id("cal-movie-" + movieId + "-" + relDate)
                        .type("MOVIE_RELEASE")
                        .date(relDate.toString())
                        .title(title)
                        .mediaType("movie")
                        .mediaId(movieId)
                        .posterPath(poster)
                        .userStatus(um.getStatus().name())
                        .build();
                    events.add(dto);
                    workEventsByKey.put("movie-" + movieId + "-" + relDate, dto);
                }
            } catch (Exception ignored) {
                // Skip individual failures
            }
        }

        // 2. Series episodes & premieres from user's library (non-dropped)
        List<UserSerie> userSeries = userSerieRepository.findAllByUserId(user.getId());
        for (UserSerie us : userSeries) {
            if (us.getStatus() == Status.DROPPED) continue;
            try {
                int serieId = us.getSerie().getId();
                Map<String, Object> details = tmdbService.getSerieDetailsMap(serieId);
                if (details == null) continue;

                String name = details.get("name") instanceof String s ? s : us.getSerie().getTitle();
                String poster = details.get("poster_path") instanceof String s ? s : us.getSerie().getPosterUrl();
                String tmdbStatus = details.get("status") instanceof String s ? s : "";
                LocalDate firstAir = parseDate(details.get("first_air_date"));
                LocalDate lastAir = parseDate(details.get("last_air_date"));

                // Skip old ended/canceled series whose last episode predates the window
                if (("Ended".equalsIgnoreCase(tmdbStatus) || "Canceled".equalsIgnoreCase(tmdbStatus))
                    && lastAir != null && lastAir.isBefore(windowStart)) {
                    continue;
                }

                Set<Integer> seasonsToInspect = new LinkedHashSet<>();

                if (details.get("next_episode_to_air") instanceof Map<?, ?> nextEp) {
                    LocalDate nextDate = parseDate(nextEp.get("air_date"));
                    int sNum = asInt(nextEp.get("season_number"));
                    if (sNum > 0 && isInWindow(nextDate, windowStart, windowEnd)) {
                        seasonsToInspect.add(sNum);
                    }
                }
                if (details.get("last_episode_to_air") instanceof Map<?, ?> lastEp) {
                    LocalDate lastDate = parseDate(lastEp.get("air_date"));
                    int sNum = asInt(lastEp.get("season_number"));
                    if (sNum > 0 && isInWindow(lastDate, windowStart, windowEnd)) {
                        seasonsToInspect.add(sNum);
                    }
                }
                if (seasonsToInspect.isEmpty() && details.get("seasons") instanceof List<?> seasons) {
                    for (Object obj : seasons) {
                        if (!(obj instanceof Map<?, ?> sMap)) continue;
                        int sNum = asInt(sMap.get("season_number"));
                        LocalDate sAir = parseDate(sMap.get("air_date"));
                        if (sNum > 0 && sAir != null
                            && !sAir.isBefore(windowStart.minusMonths(3))
                            && !sAir.isAfter(windowEnd)) {
                            seasonsToInspect.add(sNum);
                        }
                    }
                }

                int addedEpisodes = 0;
                int inspectedSeasons = 0;
                Set<String> seenEpisodeIds = new HashSet<>();

                for (Integer seasonNum : seasonsToInspect) {
                    if (inspectedSeasons >= 2) break;
                    inspectedSeasons++;
                    try {
                        Map<String, Object> seasonMap = tmdbService.getSerieSeasonDetailsMap(serieId, seasonNum);
                        if (seasonMap == null || !(seasonMap.get("episodes") instanceof List<?> episodes)) continue;

                        List<Map<?, ?>> datedEpisodes = new ArrayList<>();
                        Set<LocalDate> distinctSeasonAirDates = new HashSet<>();
                        for (Object epObj : episodes) {
                            if (!(epObj instanceof Map<?, ?> ep)) continue;
                            LocalDate airDate = parseDate(ep.get("air_date"));
                            if (airDate != null) {
                                datedEpisodes.add(ep);
                                distinctSeasonAirDates.add(airDate);
                            }
                        }

                        // If the entire season drops on the exact same day (binge release), emit one single NEW_SEASON event
                        if (datedEpisodes.size() >= 2 && distinctSeasonAirDates.size() == 1) {
                            LocalDate dropDate = distinctSeasonAirDates.iterator().next();
                            if (isInWindow(dropDate, windowStart, windowEnd)) {
                                String seasonKey = serieId + "-S" + seasonNum;
                                if (seenEpisodeIds.add(seasonKey)) {
                                    String seasonName = seasonMap.get("name") instanceof String s ? s : "";
                                    CalendarEventDTO dto = CalendarEventDTO.builder()
                                        .id("cal-season-" + serieId + "-S" + String.format("%02d", seasonNum))
                                        .type("NEW_SEASON")
                                        .date(dropDate.toString())
                                        .title(name)
                                        .subtitle(seasonName)
                                        .episodeCode(String.format("S%02d", seasonNum))
                                        .seasonNumber(seasonNum)
                                        .episodeCount(datedEpisodes.size())
                                        .mediaType("serie")
                                        .mediaId(serieId)
                                        .posterPath(poster)
                                        .userStatus(us.getStatus().name())
                                        .build();
                                    events.add(dto);
                                    workEventsByKey.putIfAbsent("serie-" + serieId + "-" + dropDate, dto);
                                    addedEpisodes++;
                                }
                            }
                            continue;
                        }

                        for (Map<?, ?> ep : datedEpisodes) {
                            LocalDate airDate = parseDate(ep.get("air_date"));
                            if (!isInWindow(airDate, windowStart, windowEnd)) continue;

                            int eNum = asInt(ep.get("episode_number"));
                            String code = String.format("S%02dE%02d", seasonNum, eNum);
                            String epKey = serieId + "-" + code;
                            if (!seenEpisodeIds.add(epKey)) continue;

                            String epName = ep.get("name") instanceof String s ? s : "";
                            CalendarEventDTO dto = CalendarEventDTO.builder()
                                .id("cal-ep-" + serieId + "-" + code)
                                .type("EPISODE_AIR")
                                .date(airDate.toString())
                                .title(name)
                                .subtitle(epName)
                                .episodeCode(code)
                                .seasonNumber(seasonNum)
                                .mediaType("serie")
                                .mediaId(serieId)
                                .posterPath(poster)
                                .userStatus(us.getStatus().name())
                                .build();
                            events.add(dto);
                            workEventsByKey.putIfAbsent("serie-" + serieId + "-" + airDate, dto);
                            addedEpisodes++;
                        }
                    } catch (Exception ignored) {
                        // Fallback below if season call fails
                    }
                }

                // Fallback: if no season episodes were added, still include next_episode_to_air or serie premiere
                if (addedEpisodes == 0) {
                    if (details.get("next_episode_to_air") instanceof Map<?, ?> nextEp) {
                        LocalDate nextDate = parseDate(nextEp.get("air_date"));
                        if (isInWindow(nextDate, windowStart, windowEnd)) {
                            int sNum = asInt(nextEp.get("season_number"));
                            int eNum = asInt(nextEp.get("episode_number"));
                            String code = String.format("S%02dE%02d", sNum, eNum);
                            String epName = nextEp.get("name") instanceof String s ? s : "";
                            CalendarEventDTO dto = CalendarEventDTO.builder()
                                .id("cal-ep-" + serieId + "-" + code)
                                .type("EPISODE_AIR")
                                .date(nextDate.toString())
                                .title(name)
                                .subtitle(epName)
                                .episodeCode(code)
                                .mediaType("serie")
                                .mediaId(serieId)
                                .posterPath(poster)
                                .userStatus(us.getStatus().name())
                                .build();
                            events.add(dto);
                            workEventsByKey.putIfAbsent("serie-" + serieId + "-" + nextDate, dto);
                            addedEpisodes++;
                        }
                    }
                    if (addedEpisodes == 0 && us.getStatus() == Status.TO_WATCH && isInWindow(firstAir, windowStart, windowEnd)) {
                        CalendarEventDTO dto = CalendarEventDTO.builder()
                            .id("cal-serie-" + serieId + "-" + firstAir)
                            .type("SERIE_RELEASE")
                            .date(firstAir.toString())
                            .title(name)
                            .mediaType("serie")
                            .mediaId(serieId)
                            .posterPath(poster)
                            .userStatus(us.getStatus().name())
                            .build();
                        events.add(dto);
                        workEventsByKey.put("serie-" + serieId + "-" + firstAir, dto);
                    }
                }
            } catch (Exception ignored) {
                // Skip individual failures
            }
        }

        // 3. Favorite People releases within window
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

                Set<String> seenForPerson = new HashSet<>();
                for (Map<?, ?> item : combined) {
                    String mediaType = "tv".equals(item.get("media_type")) ? "serie" : "movie";
                    int mediaId = asInt(item.get("id"));
                    if (mediaId == 0 || !seenForPerson.add(mediaType + "-" + mediaId)) continue;

                    LocalDate workDate = parseDate("serie".equals(mediaType) ? item.get("first_air_date") : item.get("release_date"));
                    if (!isInWindow(workDate, windowStart, windowEnd)) continue;

                    String dedupKey = mediaType + "-" + mediaId + "-" + workDate;
                    CalendarEventDTO existing = workEventsByKey.get(dedupKey);
                    if (existing != null) {
                        // Annotate existing event with favorite person name if not already set
                        if (existing.getPersonName() == null || existing.getPersonName().isBlank()) {
                            existing.setPersonId(fp.getPersonId());
                            existing.setPersonName(fp.getPersonName());
                        }
                        continue;
                    }

                    String workTitle = "serie".equals(mediaType)
                        ? (item.get("name") instanceof String s ? s : "")
                        : (item.get("title") instanceof String s ? s : "");
                    if (workTitle.isBlank()) continue;
                    String poster = item.get("poster_path") instanceof String s ? s : null;

                    CalendarEventDTO dto = CalendarEventDTO.builder()
                        .id("cal-fav-" + fp.getPersonId() + "-" + mediaType + "-" + mediaId + "-" + workDate)
                        .type("FAVORITE_PERSON")
                        .date(workDate.toString())
                        .title(workTitle)
                        .subtitle(fp.getPersonName())
                        .mediaType(mediaType)
                        .mediaId(mediaId)
                        .personId(fp.getPersonId())
                        .personName(fp.getPersonName())
                        .posterPath(poster)
                        .build();
                    events.add(dto);
                    workEventsByKey.put(dedupKey, dto);
                }
            } catch (Exception ignored) {
                // Skip individual failures
            }
        }

        events.sort(Comparator
            .comparing(CalendarEventDTO::getDate)
            .thenComparing(e -> e.getTitle() != null ? e.getTitle() : "", String.CASE_INSENSITIVE_ORDER)
            .thenComparing(e -> e.getEpisodeCode() != null ? e.getEpisodeCode() : ""));

        return events;
    }

    private LocalDate parseDate(Object raw) {
        if (!(raw instanceof String s) || s.isBlank()) return null;
        try {
            return LocalDate.parse(s.trim());
        } catch (Exception e) {
            return null;
        }
    }

    private boolean isInWindow(LocalDate date, LocalDate start, LocalDate end) {
        return date != null && !date.isBefore(start) && !date.isAfter(end);
    }

    private int asInt(Object raw) {
        return raw instanceof Number n ? n.intValue() : 0;
    }
}
