package fr.charlesmassuard.mymovies_api.repository;

import fr.charlesmassuard.mymovies_api.model.UserMovie;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.stereotype.Repository;
import jakarta.transaction.Transactional;

@Repository
public interface UserMovieRepository extends JpaRepository<UserMovie, Integer> {
    @EntityGraph(attributePaths = {"movie"})
    java.util.Optional<UserMovie> findByUserIdAndMovieId(Integer userId, int movieId);

    @EntityGraph(attributePaths = {"movie"})
    java.util.List<UserMovie> findAllByUserId(Integer userId);

    @EntityGraph(attributePaths = {"movie", "user"})
    java.util.List<UserMovie> findAllByUserIdInAndMovieId(java.util.Collection<Integer> userIds, int movieId);

    @Modifying
    @Transactional
    void deleteAllByUserId(Integer userId);
}
