package fr.charlesmassuard.mymovies_api.service;

import fr.charlesmassuard.mymovies_api.exceptions.UserException;
import fr.charlesmassuard.mymovies_api.model.MovieWatchHistory;
import fr.charlesmassuard.mymovies_api.model.SerieWatchHistory;
import fr.charlesmassuard.mymovies_api.model.User;
import fr.charlesmassuard.mymovies_api.model.UserMovie;
import fr.charlesmassuard.mymovies_api.model.UserSerie;
import fr.charlesmassuard.mymovies_api.model.UserTopItem;
import fr.charlesmassuard.mymovies_api.repository.UserMovieRepository;
import fr.charlesmassuard.mymovies_api.repository.UserRepository;
import fr.charlesmassuard.mymovies_api.repository.UserSerieRepository;
import fr.charlesmassuard.mymovies_api.repository.UserTopItemRepository;
import jakarta.transaction.Transactional;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class UserTopService {

    private static final int MAX_ITEMS = 10;
    private static final Set<String> VALID_CATEGORIES = Set.of("GLOBAL", "MOVIE", "SERIE");

    private final UserRepository userRepository;
    private final UserTopItemRepository userTopItemRepository;
    private final UserMovieRepository userMovieRepository;
    private final UserSerieRepository userSerieRepository;
    private final I18nService i18n;

    public record TopItemInput(String mediaType, int mediaId, String title, String posterPath, String releaseYear) {}

    public Map<String, List<Map<String, Object>>> getAllTops(String userEmail) throws UserException {
        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));

        Map<String, Double> ratingMap = buildUserRatingMap(user.getId());
        List<UserTopItem> all = userTopItemRepository.findAllByUserIdOrderByCategoryAscRankPositionAsc(user.getId());

        List<Map<String, Object>> globalList = new ArrayList<>();
        List<Map<String, Object>> movieList = new ArrayList<>();
        List<Map<String, Object>> serieList = new ArrayList<>();

        for (UserTopItem item : all) {
            Map<String, Object> dto = toDto(item, ratingMap);
            switch (item.getCategory()) {
                case "GLOBAL" -> globalList.add(dto);
                case "MOVIE" -> movieList.add(dto);
                case "SERIE" -> serieList.add(dto);
                default -> { /* ignore */ }
            }
        }

        Map<String, List<Map<String, Object>>> result = new LinkedHashMap<>();
        result.put("global", globalList);
        result.put("movie", movieList);
        result.put("serie", serieList);
        return result;
    }

    @Transactional
    public List<Map<String, Object>> saveTop(String userEmail, String rawCategory, List<TopItemInput> items) throws UserException {
        String category = rawCategory == null ? "" : rawCategory.trim().toUpperCase();
        if (!VALID_CATEGORIES.contains(category)) {
            throw new IllegalArgumentException("Invalid top category: " + rawCategory);
        }

        User user = userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));

        userTopItemRepository.deleteAllByUserIdAndCategory(user.getId(), category);
        userTopItemRepository.flush();

        List<UserTopItem> toSave = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        int rank = 1;

        if (items != null) {
            for (TopItemInput input : items) {
                if (rank > MAX_ITEMS) break;
                if (input == null || input.mediaId() <= 0) continue;

                String type = input.mediaType() == null ? "" : input.mediaType().trim().toLowerCase();
                if ("tv".equals(type) || "series".equals(type)) type = "serie";
                if (!"movie".equals(type) && !"serie".equals(type)) continue;

                if ("MOVIE".equals(category) && !"movie".equals(type)) continue;
                if ("SERIE".equals(category) && !"serie".equals(type)) continue;

                String dedupeKey = type + ":" + input.mediaId();
                if (!seen.add(dedupeKey)) continue;

                String safeTitle = input.title() != null ? input.title().trim() : "";
                if (safeTitle.isEmpty()) continue;
                if (safeTitle.length() > 300) safeTitle = safeTitle.substring(0, 300);

                String safePoster = input.posterPath() != null ? input.posterPath().trim() : "";
                if (safePoster.length() > 300) safePoster = safePoster.substring(0, 300);

                String safeYear = input.releaseYear() != null ? input.releaseYear().trim() : "";
                if (safeYear.length() > 16) safeYear = safeYear.substring(0, 16);

                toSave.add(UserTopItem.builder()
                    .user(user)
                    .category(category)
                    .rankPosition(rank++)
                    .mediaType(type)
                    .mediaId(input.mediaId())
                    .title(safeTitle)
                    .posterPath(safePoster)
                    .releaseYear(safeYear)
                    .build());
            }
        }

        if (!toSave.isEmpty()) {
            userTopItemRepository.saveAll(toSave);
        }

        Map<String, Double> ratingMap = buildUserRatingMap(user.getId());
        return toSave.stream().map(i -> toDto(i, ratingMap)).toList();
    }

    private Map<String, Double> buildUserRatingMap(int userId) {
        Map<String, Double> ratings = new HashMap<>();

        for (UserMovie um : userMovieRepository.findAllByUserId(userId)) {
            if (um.getMovie() == null) continue;
            List<Integer> scores = new ArrayList<>();
            if (um.getRating() > 0) scores.add(um.getRating());
            if (um.getWatchHistories() != null) {
                for (MovieWatchHistory h : um.getWatchHistories()) {
                    if (h.getRating() > 0) scores.add(h.getRating());
                }
            }
            if (!scores.isEmpty()) {
                double avg = scores.stream().mapToInt(Integer::intValue).average().orElse(0);
                ratings.put("movie:" + um.getMovie().getId(), Math.round(avg * 10.0) / 10.0);
            }
        }

        for (UserSerie us : userSerieRepository.findAllByUserId(userId)) {
            if (us.getSerie() == null) continue;
            List<Integer> scores = new ArrayList<>();
            if (us.getRating() > 0) scores.add(us.getRating());
            if (us.getWatchHistories() != null) {
                for (SerieWatchHistory h : us.getWatchHistories()) {
                    if (h.getRating() > 0) scores.add(h.getRating());
                }
            }
            if (!scores.isEmpty()) {
                double avg = scores.stream().mapToInt(Integer::intValue).average().orElse(0);
                ratings.put("serie:" + us.getSerie().getId(), Math.round(avg * 10.0) / 10.0);
            }
        }

        return ratings;
    }

    private Map<String, Object> toDto(UserTopItem item, Map<String, Double> ratingMap) {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("rank", item.getRankPosition());
        dto.put("category", item.getCategory());
        dto.put("mediaType", item.getMediaType());
        dto.put("mediaId", item.getMediaId());
        dto.put("title", item.getTitle());
        dto.put("posterPath", item.getPosterPath() != null ? item.getPosterPath() : "");
        dto.put("releaseYear", item.getReleaseYear() != null ? item.getReleaseYear() : "");
        Double userRating = ratingMap.get(item.getMediaType() + ":" + item.getMediaId());
        dto.put("rating", userRating != null ? userRating : 0);
        return dto;
    }
}
