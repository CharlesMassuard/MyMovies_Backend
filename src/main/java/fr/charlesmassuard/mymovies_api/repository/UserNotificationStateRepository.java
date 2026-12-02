package fr.charlesmassuard.mymovies_api.repository;

import fr.charlesmassuard.mymovies_api.model.UserNotificationState;
import jakarta.transaction.Transactional;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.stereotype.Repository;

@Repository
public interface UserNotificationStateRepository extends JpaRepository<UserNotificationState, Integer> {
    List<UserNotificationState> findAllByUserId(Integer userId);
    Optional<UserNotificationState> findByUserIdAndNotificationKey(Integer userId, String notificationKey);

    @Modifying
    @Transactional
    void deleteAllByUserId(Integer userId);
}
