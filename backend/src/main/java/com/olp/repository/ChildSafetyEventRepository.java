package com.olp.repository;

import com.olp.entity.ChildSafetyEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface ChildSafetyEventRepository extends JpaRepository<ChildSafetyEvent, Integer> {

    @Query("SELECT e FROM ChildSafetyEvent e JOIN FETCH e.childProfile c "
            + "WHERE c.parent.id = :parentId AND e.acknowledgedAt IS NULL ORDER BY e.createdAt DESC")
    List<ChildSafetyEvent> findUnacknowledgedForParent(@Param("parentId") Integer parentId);

    /** Ownership-scoped lookup: another family's event is indistinguishable from a missing one. */
    @Query("SELECT e FROM ChildSafetyEvent e JOIN FETCH e.childProfile c WHERE e.id = :id AND c.parent.id = :parentId")
    java.util.Optional<ChildSafetyEvent> findByIdAndParentId(@Param("id") Integer id, @Param("parentId") Integer parentId);
}
