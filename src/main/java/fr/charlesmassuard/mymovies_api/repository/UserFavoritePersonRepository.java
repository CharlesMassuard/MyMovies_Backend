package fr.charlesmassuard.mymovies_api.repository;

import fr.charlesmassuard.mymovies_api.model.UserFavoritePerson;
import jakarta.transaction.Transactional;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.stereotype.Repository;

@Repository
public interface UserFavoritePersonRepository extends JpaRepository<UserFavoritePerson, Integer> {
    List<UserFavoritePerson> findAllByUserId(Integer userId);
    Optional<UserFavoritePerson> findByUserIdAndPersonId(Integer userId, int personId);
    boolean existsByUserIdAndPersonId(Integer userId, int personId);

    @Modifying
    @Transactional
    void deleteByUserIdAndPersonId(Integer userId, int personId);

    @Modifying
    @Transactional
    void deleteAllByUserId(Integer userId);
}
