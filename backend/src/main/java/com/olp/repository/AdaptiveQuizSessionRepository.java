package com.olp.repository;

import com.olp.entity.AdaptiveQuizSession;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import java.util.Optional;

@Repository
public interface AdaptiveQuizSessionRepository extends JpaRepository<AdaptiveQuizSession, Integer> {

    @Query("SELECT s FROM AdaptiveQuizSession s JOIN FETCH s.childProfile WHERE s.id = :sessionId AND s.childProfile.id = :childId")
    Optional<AdaptiveQuizSession> findByIdAndChildProfileId(@Param("sessionId") Integer sessionId, @Param("childId") Integer childId);
}