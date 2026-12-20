package com.olp.repository;

import com.olp.entity.StudentSubtopicMastery;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import java.util.List;
import java.util.Optional;

@Repository
public interface StudentSubtopicMasteryRepository extends JpaRepository<StudentSubtopicMastery, Integer> {
    @Query("SELECT m FROM StudentSubtopicMastery m JOIN FETCH m.subtopic WHERE m.student.id = :studentId AND m.subtopic.course.id = :courseId")
    List<StudentSubtopicMastery> findByStudentIdAndCourseId(@Param("studentId") Integer studentId, @Param("courseId") Integer courseId);

    @Query("SELECT m FROM StudentSubtopicMastery m WHERE m.student.id = :studentId AND m.subtopic.id = :subtopicId")
    Optional<StudentSubtopicMastery> findByStudentIdAndSubtopicId(@Param("studentId") Integer studentId, @Param("subtopicId") Integer subtopicId);

    @Query("SELECT m FROM StudentSubtopicMastery m JOIN FETCH m.subtopic WHERE m.childProfile.id = :childId AND m.subtopic.course.id = :courseId")
    List<StudentSubtopicMastery> findByChildProfileIdAndCourseId(@Param("childId") Integer childId, @Param("courseId") Integer courseId);

    @Query("SELECT m FROM StudentSubtopicMastery m WHERE m.childProfile.id = :childId AND m.subtopic.id = :subtopicId")
    Optional<StudentSubtopicMastery> findByChildProfileIdAndSubtopicId(@Param("childId") Integer childId, @Param("subtopicId") Integer subtopicId);
}