package fr.charlesmassuard.mymovies_api.repository;

import fr.charlesmassuard.mymovies_api.model.UserTopItem;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface UserTopItemRepository extends JpaRepository<UserTopItem, Long> {

    List<UserTopItem> findAllByUserIdOrderByCategoryAscRankPositionAsc(int userId);

    List<UserTopItem> findAllByUserIdAndCategoryOrderByRankPositionAsc(int userId, String category);

    void deleteAllByUserIdAndCategory(int userId, String category);

    void deleteAllByUserId(int userId);
}
