package com.olp.repository;

import com.olp.entity.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface UserRepository extends JpaRepository<User, Integer> {

    // Spring Data JPA generates the query automatically from the method name
    Optional<User> findByEmail(String email);

    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select u from User u where u.id = :id")
    Optional<User> lockForPhoneVerification(@Param("id") Integer id);

    // Used to check for duplicate email during registration
    boolean existsByEmail(String email);

    boolean existsByPhoneNumber(String phoneNumber);
}
