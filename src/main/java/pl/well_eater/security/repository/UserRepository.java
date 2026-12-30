package pl.well_eater.security.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import pl.well_eater.security.model.UserEntity;

import java.util.Optional;

@Repository
public interface UserRepository extends JpaRepository<UserEntity, Long> {
    Optional<UserEntity> findByUsername(String username);
    boolean existsByUsername(String username);
    boolean existsByRolesContaining(String role);

    /** Forgets loaded accounts, so that the next check in the same request uses the new password. */
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query("UPDATE UserEntity u SET u.password = :password, u.sessionKey = :sessionKey WHERE u.username = :username")
    void changePassword(@Param("username") String username, @Param("password") String password, @Param("sessionKey") String sessionKey);

    @Modifying
    @Query("DELETE FROM UserEntity u WHERE u.username = :username")
    void deleteAccount(@Param("username") String username);
}
