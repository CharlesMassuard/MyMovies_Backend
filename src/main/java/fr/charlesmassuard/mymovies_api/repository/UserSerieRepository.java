package fr.charlesmassuard.mymovies_api.repository;

import fr.charlesmassuard.mymovies_api.model.UserSerie;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.stereotype.Repository;
import jakarta.transaction.Transactional;

@Repository
public interface UserSerieRepository extends JpaRepository<UserSerie, Integer> {
    @EntityGraph(attributePaths = {"serie"})
    java.util.Optional<UserSerie> findByUserIdAndSerieId(Integer userId, int serieId);

    @EntityGraph(attributePaths = {"serie"})
    java.util.List<UserSerie> findAllByUserId(Integer userId);

    @EntityGraph(attributePaths = {"serie", "user"})
    java.util.List<UserSerie> findAllByUserIdInAndSerieId(java.util.Collection<Integer> userIds, int serieId);

    @Modifying
    @Transactional
    void deleteAllByUserId(Integer userId);
}
