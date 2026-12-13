package fr.charlesmassuard.mymovies_api.service;

import fr.charlesmassuard.mymovies_api.exceptions.UserException;
import fr.charlesmassuard.mymovies_api.model.MovieWatchHistory;
import fr.charlesmassuard.mymovies_api.model.SerieWatchHistory;
import fr.charlesmassuard.mymovies_api.model.Status;
import fr.charlesmassuard.mymovies_api.model.User;
import fr.charlesmassuard.mymovies_api.model.UserFriendship;
import fr.charlesmassuard.mymovies_api.model.UserMovie;
import fr.charlesmassuard.mymovies_api.model.UserSerie;
import fr.charlesmassuard.mymovies_api.repository.UserFriendshipRepository;
import fr.charlesmassuard.mymovies_api.repository.UserMovieRepository;
import fr.charlesmassuard.mymovies_api.repository.UserRepository;
import fr.charlesmassuard.mymovies_api.repository.UserSerieRepository;
import jakarta.transaction.Transactional;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class FriendshipService {

    private final UserRepository userRepository;
    private final UserFriendshipRepository friendshipRepository;
    private final UserMovieRepository userMovieRepository;
    private final UserSerieRepository userSerieRepository;
    private final UserService userService;
    private final I18nService i18n;

    public Map<String, Object> getFriendsOverview(String userEmail) throws UserException {
        User me = getUserByEmail(userEmail);
        String myCode = userService.ensureProfileCode(me);
        Map<String, Double> myRatings = buildRatingMap(me.getId());

        List<UserFriendship> accepted = friendshipRepository.findAllByUserIdAndStatus(me.getId(), "ACCEPTED");
        List<UserFriendship> incoming = friendshipRepository.findIncomingPending(me.getId());
        List<UserFriendship> outgoing = friendshipRepository.findOutgoingPending(me.getId());

        List<Map<String, Object>> friendsList = new ArrayList<>();
        for (UserFriendship f : accepted) {
            User other = f.getRequester().getId().equals(me.getId()) ? f.getAddressee() : f.getRequester();
            String otherCode = userService.ensureProfileCode(other);

            List<UserMovie> otherMovies = userMovieRepository.findAllByUserId(other.getId());
            List<UserSerie> otherSeries = userSerieRepository.findAllByUserId(other.getId());
            long moviesWatched = otherMovies.stream().filter(m -> m.getStatus() == Status.WATCHED).count();
            long seriesWatched = otherSeries.stream().filter(s -> s.getStatus() == Status.WATCHED).count();

            Map<String, Double> otherRatings = buildRatingMapFromLists(otherMovies, otherSeries);
            Map<String, Object> compatibility = computeCompatibility(myRatings, otherRatings);

            Map<String, Object> item = new LinkedHashMap<>();
            item.put("friendshipId", f.getId());
            item.put("pseudo", other.getPseudo());
            item.put("profileCode", otherCode);
            item.put("publicProfile", Boolean.TRUE.equals(other.getPublicProfile()));
            item.put("moviesWatched", moviesWatched);
            item.put("seriesWatched", seriesWatched);
            item.put("compatibility", compatibility);
            item.put("since", f.getAcceptedAt() != null ? f.getAcceptedAt() : f.getCreatedAt());
            friendsList.add(item);
        }

        List<Map<String, Object>> incomingList = new ArrayList<>();
        for (UserFriendship f : incoming) {
            User req = f.getRequester();
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("friendshipId", f.getId());
            item.put("pseudo", req.getPseudo());
            item.put("profileCode", userService.ensureProfileCode(req));
            item.put("createdAt", f.getCreatedAt());
            incomingList.add(item);
        }

        List<Map<String, Object>> outgoingList = new ArrayList<>();
        for (UserFriendship f : outgoing) {
            User addr = f.getAddressee();
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("friendshipId", f.getId());
            item.put("pseudo", addr.getPseudo());
            item.put("profileCode", userService.ensureProfileCode(addr));
            item.put("createdAt", f.getCreatedAt());
            outgoingList.add(item);
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("myProfileCode", myCode);
        result.put("myUsername", myCode);
        result.put("friends", friendsList);
        result.put("incomingRequests", incomingList);
        result.put("outgoingRequests", outgoingList);
        return result;
    }

    public List<Map<String, Object>> searchUsers(String userEmail, String rawQuery) throws UserException {
        User me = getUserByEmail(userEmail);
        String q = rawQuery == null ? "" : rawQuery.trim();
        if (q.startsWith("@")) q = q.substring(1).trim();
        if (q.length() < 2) return List.of();

        Map<Integer, User> found = new LinkedHashMap<>();
        userRepository.findByProfileCodeIgnoreCase(q).ifPresent(u -> {
            if (!u.getId().equals(me.getId())) found.put(u.getId(), u);
        });
        for (User u : userRepository.findTop12ByProfileCodeContainingIgnoreCase(q)) {
            if (!u.getId().equals(me.getId())) found.putIfAbsent(u.getId(), u);
        }

        List<Map<String, Object>> results = new ArrayList<>();
        for (User target : found.values()) {
            Optional<UserFriendship> rel = friendshipRepository.findBetweenUsers(me.getId(), target.getId());
            String relStatus = resolveRelationStatus(rel.orElse(null), me.getId());
            Map<String, Object> dto = new LinkedHashMap<>();
            dto.put("pseudo", target.getPseudo());
            dto.put("profileCode", userService.ensureProfileCode(target));
            dto.put("publicProfile", Boolean.TRUE.equals(target.getPublicProfile()));
            dto.put("relationStatus", relStatus);
            dto.put("friendshipId", rel.map(UserFriendship::getId).orElse(null));
            results.add(dto);
        }
        return results;
    }

    @Transactional
    public Map<String, Object> sendFriendRequest(String userEmail, String rawProfileCode) throws UserException {
        User me = getUserByEmail(userEmail);
        String code = rawProfileCode == null ? "" : rawProfileCode.trim();
        if (code.startsWith("@")) code = code.substring(1).trim();
        if (code.isEmpty()) {
            throw new UserException(i18n.get("error.userNotFound"));
        }

        User target = userRepository.findByProfileCodeIgnoreCase(code)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));

        if (target.getId().equals(me.getId())) {
            throw new UserException("Vous ne pouvez pas vous ajouter vous-même");
        }

        Optional<UserFriendship> existingOpt = friendshipRepository.findBetweenUsers(me.getId(), target.getId());
        if (existingOpt.isPresent()) {
            UserFriendship existing = existingOpt.get();
            if ("ACCEPTED".equals(existing.getStatus())) {
                return Map.of("status", "ACCEPTED", "friendshipId", existing.getId());
            }
            // If target already sent us a request, auto-accept!
            if (existing.getAddressee().getId().equals(me.getId())) {
                existing.setStatus("ACCEPTED");
                existing.setAcceptedAt(LocalDateTime.now());
                friendshipRepository.save(existing);
                return Map.of("status", "ACCEPTED", "friendshipId", existing.getId());
            }
            return Map.of("status", "PENDING_SENT", "friendshipId", existing.getId());
        }

        UserFriendship created = UserFriendship.builder()
            .requester(me)
            .addressee(target)
            .status("PENDING")
            .createdAt(LocalDateTime.now())
            .build();
        friendshipRepository.save(created);
        return Map.of("status", "PENDING_SENT", "friendshipId", created.getId());
    }

    @Transactional
    public void acceptFriendRequest(String userEmail, Long friendshipId) throws UserException {
        User me = getUserByEmail(userEmail);
        UserFriendship f = friendshipRepository.findById(friendshipId)
            .orElseThrow(() -> new UserException("Demande introuvable"));
        if (!f.getAddressee().getId().equals(me.getId())) {
            throw new UserException(i18n.get("error.unauthorized"));
        }
        f.setStatus("ACCEPTED");
        f.setAcceptedAt(LocalDateTime.now());
        friendshipRepository.save(f);
    }

    @Transactional
    public void removeFriendship(String userEmail, Long friendshipId) throws UserException {
        User me = getUserByEmail(userEmail);
        UserFriendship f = friendshipRepository.findById(friendshipId)
            .orElseThrow(() -> new UserException("Relation introuvable"));
        if (!f.getRequester().getId().equals(me.getId()) && !f.getAddressee().getId().equals(me.getId())) {
            throw new UserException(i18n.get("error.unauthorized"));
        }
        friendshipRepository.delete(f);
    }

    public List<Map<String, Object>> getFriendsActivityForMedia(String userEmail, String mediaType, int mediaId) throws UserException {
        User me = getUserByEmail(userEmail);
        List<UserFriendship> accepted = friendshipRepository.findAllByUserIdAndStatus(me.getId(), "ACCEPTED");
        if (accepted.isEmpty()) return List.of();

        Map<Integer, User> friendById = new HashMap<>();
        for (UserFriendship f : accepted) {
            User other = f.getRequester().getId().equals(me.getId()) ? f.getAddressee() : f.getRequester();
            friendById.put(other.getId(), other);
        }

        List<Map<String, Object>> result = new ArrayList<>();
        String normalizedType = mediaType == null ? "" : mediaType.trim().toLowerCase();

        if ("movie".equals(normalizedType)) {
            List<UserMovie> entries = userMovieRepository.findAllByUserIdInAndMovieId(friendById.keySet(), mediaId);
            for (UserMovie um : entries) {
                if (um.getUser() == null) continue;
                User friend = friendById.get(um.getUser().getId());
                if (friend == null) continue;

                List<Integer> scores = new ArrayList<>();
                if (um.getRating() > 0) scores.add(um.getRating());
                int watchCount = um.getStatus() == Status.WATCHED ? 1 : 0;
                if (um.getWatchHistories() != null) {
                    watchCount += um.getWatchHistories().size();
                    for (MovieWatchHistory h : um.getWatchHistories()) {
                        if (h.getRating() > 0) scores.add(h.getRating());
                    }
                }
                double rating = scores.isEmpty() ? 0 : Math.round(scores.stream().mapToInt(Integer::intValue).average().orElse(0) * 10.0) / 10.0;
                String comment = um.getCommentaire() != null && !"NO_COMMENT".equals(um.getCommentaire()) ? um.getCommentaire().trim() : "";

                Map<String, Object> dto = new LinkedHashMap<>();
                dto.put("pseudo", friend.getPseudo());
                dto.put("profileCode", userService.ensureProfileCode(friend));
                dto.put("status", um.getStatus().name());
                dto.put("rating", rating);
                dto.put("comment", comment);
                dto.put("dateViewed", um.getDateViewed());
                dto.put("watchCount", watchCount);
                result.add(dto);
            }
        } else if ("serie".equals(normalizedType) || "tv".equals(normalizedType)) {
            List<UserSerie> entries = userSerieRepository.findAllByUserIdInAndSerieId(friendById.keySet(), mediaId);
            for (UserSerie us : entries) {
                if (us.getUser() == null) continue;
                User friend = friendById.get(us.getUser().getId());
                if (friend == null) continue;

                List<Integer> scores = new ArrayList<>();
                if (us.getRating() > 0) scores.add(us.getRating());
                int watchCount = us.getStatus() == Status.WATCHED ? 1 : 0;
                if (us.getWatchHistories() != null) {
                    watchCount += us.getWatchHistories().size();
                    for (SerieWatchHistory h : us.getWatchHistories()) {
                        if (h.getRating() > 0) scores.add(h.getRating());
                    }
                }
                double rating = scores.isEmpty() ? 0 : Math.round(scores.stream().mapToInt(Integer::intValue).average().orElse(0) * 10.0) / 10.0;
                String comment = us.getCommentaire() != null && !"NO_COMMENT".equals(us.getCommentaire()) ? us.getCommentaire().trim() : "";

                Map<String, Object> dto = new LinkedHashMap<>();
                dto.put("pseudo", friend.getPseudo());
                dto.put("profileCode", userService.ensureProfileCode(friend));
                dto.put("status", us.getStatus().name());
                dto.put("rating", rating);
                dto.put("comment", comment);
                dto.put("dateViewed", us.getDateViewed());
                dto.put("watchCount", watchCount);
                result.add(dto);
            }
        }

        // Sort: rated entries first (highest rating first), then WATCHED, WATCHING, TO_WATCH
        result.sort(Comparator
            .comparingDouble((Map<String, Object> m) -> -((Number) m.get("rating")).doubleValue())
            .thenComparing(m -> !"WATCHED".equals(m.get("status")))
            .thenComparing(m -> String.valueOf(m.get("pseudo")), String.CASE_INSENSITIVE_ORDER));

        return result;
    }

    public boolean areFriends(int userA, int userB) {
        return friendshipRepository.findBetweenUsers(userA, userB)
            .map(f -> "ACCEPTED".equals(f.getStatus()))
            .orElse(false);
    }

    public String getRelationStatus(int viewerId, int targetId) {
        if (viewerId == targetId) return "SELF";
        return resolveRelationStatus(friendshipRepository.findBetweenUsers(viewerId, targetId).orElse(null), viewerId);
    }

    public Long getFriendshipIdBetween(int userA, int userB) {
        return friendshipRepository.findBetweenUsers(userA, userB)
            .map(UserFriendship::getId)
            .orElse(null);
    }

    public Map<String, Object> computeCompatibilityBetweenUsers(int userA, int userB) {
        return computeCompatibility(buildRatingMap(userA), buildRatingMap(userB));
    }

    public Map<String, Object> computeCompatibility(Map<String, Double> ratingsA, Map<String, Double> ratingsB) {
        int commonCount = 0;
        double totalSim = 0;
        for (Map.Entry<String, Double> e : ratingsA.entrySet()) {
            Double other = ratingsB.get(e.getKey());
            if (other != null && other > 0 && e.getValue() > 0) {
                commonCount++;
                double diff = Math.abs(e.getValue() - other);
                // 0 diff -> 100%, 9 diff -> 0%
                totalSim += Math.max(0.0, 1.0 - (diff / 9.0));
            }
        }
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("commonCount", commonCount);
        map.put("score", commonCount > 0 ? (int) Math.round((totalSim / commonCount) * 100.0) : null);
        return map;
    }

    private Map<String, Double> buildRatingMap(int userId) {
        return buildRatingMapFromLists(
            userMovieRepository.findAllByUserId(userId),
            userSerieRepository.findAllByUserId(userId)
        );
    }

    private Map<String, Double> buildRatingMapFromLists(List<UserMovie> movies, List<UserSerie> series) {
        Map<String, Double> map = new HashMap<>();
        for (UserMovie um : movies) {
            if (um.getMovie() != null && um.getRating() > 0) {
                map.put("movie:" + um.getMovie().getId(), (double) um.getRating());
            }
        }
        for (UserSerie us : series) {
            if (us.getSerie() != null && us.getRating() > 0) {
                map.put("serie:" + us.getSerie().getId(), (double) us.getRating());
            }
        }
        return map;
    }

    private String resolveRelationStatus(UserFriendship f, int meId) {
        if (f == null) return "NONE";
        if ("ACCEPTED".equals(f.getStatus())) return "ACCEPTED";
        return f.getRequester().getId().equals(meId) ? "PENDING_SENT" : "PENDING_RECEIVED";
    }

    private User getUserByEmail(String userEmail) throws UserException {
        return userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));
    }
}
