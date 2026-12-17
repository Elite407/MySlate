package com.olp.repository;

import com.olp.entity.ChildProfile;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface ChildProfileRepository extends JpaRepository<ChildProfile, Integer> {

    @Query("SELECT c FROM ChildProfile c WHERE c.parent.id = :parentId AND c.active = true ORDER BY c.id ASC")
    List<ChildProfile> findActiveByParentId(@Param("parentId") Integer parentId);

    @Query("SELECT COUNT(c) FROM ChildProfile c WHERE c.parent.id = :parentId AND c.active = true")
    long countActiveByParentId(@Param("parentId") Integer parentId);

    /** Ownership-scoped lookup: another parent's child is indistinguishable from a missing one. */
    @Query("SELECT c FROM ChildProfile c WHERE c.id = :id AND c.parent.id = :parentId")
    Optional<ChildProfile> findByIdAndParentId(@Param("id") Integer id, @Param("parentId") Integer parentId);

    /** Used by the JWT filter on every child request: profile and owning parent in one query. */
    @Query("SELECT c FROM ChildProfile c JOIN FETCH c.parent WHERE c.id = :id")
    Optional<ChildProfile> findByIdWithParent(@Param("id") Integer id);
}
