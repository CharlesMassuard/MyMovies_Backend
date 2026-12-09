package fr.charlesmassuard.mymovies_api.service;

import fr.charlesmassuard.mymovies_api.exceptions.UserException;
import fr.charlesmassuard.mymovies_api.model.User;
import fr.charlesmassuard.mymovies_api.model.UserWatchedEpisode;
import fr.charlesmassuard.mymovies_api.repository.UserRepository;
import fr.charlesmassuard.mymovies_api.repository.UserWatchedEpisodeRepository;
import jakarta.transaction.Transactional;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class UserWatchedEpisodeService {

    private final UserWatchedEpisodeRepository watchedEpisodeRepository;
    private final UserRepository userRepository;
    private final I18nService i18n;

    private User findUser(String userEmail) throws UserException {
        return userRepository.findByMail(userEmail)
            .orElseThrow(() -> new UserException(i18n.get("error.userNotFound")));
    }

    public Map<Integer, List<Integer>> getWatchedEpisodesBySerie(String userEmail, int serieId) throws UserException {
        User user = findUser(userEmail);
        List<UserWatchedEpisode> entries = watchedEpisodeRepository.findAllByUserIdAndSerieId(user.getId(), serieId);

        Map<Integer, List<Integer>> grouped = new HashMap<>();
        for (UserWatchedEpisode entry : entries) {
            grouped.computeIfAbsent(entry.getSeasonNumber(), k -> new ArrayList<>()).add(entry.getEpisodeNumber());
        }
        grouped.values().forEach(Collections::sort);
        return grouped;
    }

    public List<Integer> getWatchedEpisodesBySeason(String userEmail, int serieId, int seasonNumber) throws UserException {
        User user = findUser(userEmail);
        return watchedEpisodeRepository
            .findAllByUserIdAndSerieIdAndSeasonNumber(user.getId(), serieId, seasonNumber)
            .stream()
            .map(UserWatchedEpisode::getEpisodeNumber)
            .sorted()
            .toList();
    }

    @Transactional
    public void setEpisodeWatched(
        String userEmail,
        int serieId,
        int seasonNumber,
        int episodeNumber,
        boolean watched
    ) throws UserException {
        User user = findUser(userEmail);
        if (watched) {
            boolean exists = watchedEpisodeRepository.existsByUserIdAndSerieIdAndSeasonNumberAndEpisodeNumber(
                user.getId(),
                serieId,
                seasonNumber,
                episodeNumber
            );
            if (!exists) {
                watchedEpisodeRepository.save(UserWatchedEpisode.builder()
                    .user(user)
                    .serieId(serieId)
                    .seasonNumber(seasonNumber)
                    .episodeNumber(episodeNumber)
                    .watchedAt(LocalDateTime.now())
                    .build());
            }
        } else {
            watchedEpisodeRepository.deleteByUserIdAndSerieIdAndSeasonNumberAndEpisodeNumber(
                user.getId(),
                serieId,
                seasonNumber,
                episodeNumber
            );
        }
    }

    @Transactional
    public List<Integer> setSeasonWatchedEpisodes(
        String userEmail,
        int serieId,
        int seasonNumber,
        List<Integer> episodeNumbers
    ) throws UserException {
        User user = findUser(userEmail);
        Set<Integer> desired = new HashSet<>();
        if (episodeNumbers != null) {
            for (Integer ep : episodeNumbers) {
                if (ep != null && ep > 0) desired.add(ep);
            }
        }

        List<UserWatchedEpisode> existing = watchedEpisodeRepository
            .findAllByUserIdAndSerieIdAndSeasonNumber(user.getId(), serieId, seasonNumber);

        Set<Integer> existingNums = new HashSet<>();
        List<UserWatchedEpisode> toDelete = new ArrayList<>();
        for (UserWatchedEpisode entry : existing) {
            existingNums.add(entry.getEpisodeNumber());
            if (!desired.contains(entry.getEpisodeNumber())) {
                toDelete.add(entry);
            }
        }

        if (!toDelete.isEmpty()) {
            watchedEpisodeRepository.deleteAll(toDelete);
        }

        LocalDateTime now = LocalDateTime.now();
        List<UserWatchedEpisode> toInsert = new ArrayList<>();
        for (Integer epNum : desired) {
            if (!existingNums.contains(epNum)) {
                toInsert.add(UserWatchedEpisode.builder()
                    .user(user)
                    .serieId(serieId)
                    .seasonNumber(seasonNumber)
                    .episodeNumber(epNum)
                    .watchedAt(now)
                    .build());
            }
        }

        if (!toInsert.isEmpty()) {
            watchedEpisodeRepository.saveAll(toInsert);
        }

        List<Integer> sorted = new ArrayList<>(desired);
        Collections.sort(sorted);
        return sorted;
    }
}
