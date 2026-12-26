package com.olp.repository;

import com.olp.entity.Question;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface QuestionRepository extends JpaRepository<Question, Integer> {

    @Query("SELECT q FROM Question q LEFT JOIN FETCH q.course LEFT JOIN FETCH q.createdBy WHERE q.id = :id")
    Optional<Question> findByIdWithDetails(@Param("id") Integer id);

    @Query("SELECT DISTINCT q FROM Question q LEFT JOIN FETCH q.subtopics qs LEFT JOIN FETCH qs.subtopic " +
           "WHERE q.course.id = :courseId AND q.isLatest = true AND q.requiresManualGrading = false")
    List<Question> findAdaptiveEligibleQuestionsByCourseId(@Param("courseId") Integer courseId);
}

