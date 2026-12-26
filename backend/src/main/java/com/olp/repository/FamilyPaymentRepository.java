package com.olp.repository;

import com.olp.entity.FamilyPayment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface FamilyPaymentRepository extends JpaRepository<FamilyPayment, Integer> {

    @Query("SELECT p FROM FamilyPayment p WHERE p.parent.id = :parentId ORDER BY p.id DESC LIMIT 12")
    List<FamilyPayment> findRecentByParentId(@Param("parentId") Integer parentId);
}
