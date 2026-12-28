package com.olp.repository;

import com.olp.entity.FamilySubscription;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

@Repository
public interface FamilySubscriptionRepository extends JpaRepository<FamilySubscription, Integer> {

    @Query("SELECT f FROM FamilySubscription f WHERE f.parent.id = :parentId "
            + "AND f.status IN ('TRIALING', 'ACTIVE', 'PAST_DUE')")
    Optional<FamilySubscription> findLiveByParentId(@Param("parentId") Integer parentId);

    /** Families whose paid month has ended, always in the same order. */
    @Query("SELECT f.parent.id FROM FamilySubscription f WHERE f.currentPeriodEnd <= :now "
            + "AND f.status IN ('TRIALING', 'ACTIVE', 'PAST_DUE') ORDER BY f.parent.id")
    List<Integer> findParentIdsDue(@Param("now") LocalDateTime now);
}
