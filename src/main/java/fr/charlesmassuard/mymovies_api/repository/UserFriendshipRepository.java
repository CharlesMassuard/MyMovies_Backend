package fr.charlesmassuard.mymovies_api.repository;

import fr.charlesmassuard.mymovies_api.model.UserFriendship;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

@Repository
public interface UserFriendshipRepository extends JpaRepository<UserFriendship, Long> {

    @Query("SELECT f FROM UserFriendship f JOIN FETCH f.requester JOIN FETCH f.addressee " +
           "WHERE (f.requester.id = :userId OR f.addressee.id = :userId) AND f.status = :status " +
           "ORDER BY COALESCE(f.acceptedAt, f.createdAt) DESC")
    List<UserFriendship> findAllByUserIdAndStatus(@Param("userId") int userId, @Param("status") String status);

    @Query("SELECT f FROM UserFriendship f JOIN FETCH f.requester JOIN FETCH f.addressee " +
           "WHERE f.addressee.id = :userId AND f.status = 'PENDING' ORDER BY f.createdAt DESC")
    List<UserFriendship> findIncomingPending(@Param("userId") int userId);

    @Query("SELECT f FROM UserFriendship f JOIN FETCH f.requester JOIN FETCH f.addressee " +
           "WHERE f.requester.id = :userId AND f.status = 'PENDING' ORDER BY f.createdAt DESC")
    List<UserFriendship> findOutgoingPending(@Param("userId") int userId);

    @Query("SELECT f FROM UserFriendship f WHERE " +
           "(f.requester.id = :userA AND f.addressee.id = :userB) OR " +
           "(f.requester.id = :userB AND f.addressee.id = :userA)")
    Optional<UserFriendship> findBetweenUsers(@Param("userA") int userA, @Param("userB") int userB);

    void deleteAllByRequesterIdOrAddresseeId(int requesterId, int addresseeId);
}
