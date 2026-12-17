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
}
