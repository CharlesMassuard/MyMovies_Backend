package fr.charlesmassuard.mymovies_api.repository;

import fr.charlesmassuard.mymovies_api.model.UserWatchedEpisode;
import jakarta.transaction.Transactional;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface UserWatchedEpisodeRepository extends JpaRepository<UserWatchedEpisode, Integer> {
    List<UserWatchedEpisode> findAllByUserId(int userId);

    List<UserWatchedEpisode> findAllByUserIdAndSerieId(int userId, int serieId);

    List<UserWatchedEpisode> findAllByUserIdAndSerieIdAndSeasonNumber(int userId, int serieId, int seasonNumber);

    boolean existsByUserIdAndSerieIdAndSeasonNumberAndEpisodeNumber(
        int userId,
        int serieId,
        int seasonNumber,
        int episodeNumber
    );

    @Transactional
    void deleteByUserIdAndSerieIdAndSeasonNumberAndEpisodeNumber(
        int userId,
        int serieId,
        int seasonNumber,
        int episodeNumber
    );

    @Transactional
    void deleteAllByUserIdAndSerieIdAndSeasonNumber(int userId, int serieId, int seasonNumber);

    @Transactional
    void deleteAllByUserId(int userId);
}
