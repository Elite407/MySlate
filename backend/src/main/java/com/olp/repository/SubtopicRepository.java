package com.olp.repository;

import com.olp.entity.Course;
import com.olp.entity.Subtopic;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import java.util.List;
import java.util.Optional;

@Repository
public interface SubtopicRepository extends JpaRepository<Subtopic, Integer> {
    @Query("SELECT s FROM Subtopic s WHERE s.course.id = :courseId ORDER BY s.id ASC")
    List<Subtopic> findByCourseId(@Param("courseId") Integer courseId);

    @Query("SELECT s FROM Subtopic s WHERE s.course.id = :courseId AND s.slug = :slug")
    Optional<Subtopic> findByCourseIdAndSlug(@Param("courseId") Integer courseId, @Param("slug") String slug);

    @Query("SELECT c FROM Course c "
            + "WHERE c.status = com.olp.entity.CourseStatus.PUBLISHED "
            + "AND c.isDeleted = false "
            + "AND EXISTS (SELECT 1 FROM Subtopic s WHERE s.course = c AND s.band IS NOT NULL) "
            + "ORDER BY c.id ASC")
    List<Course> findPublishedCoursesWithBandedSubtopics();

    @Query("SELECT s FROM Subtopic s WHERE s.course.id = :courseId AND s.band IS NOT NULL ORDER BY s.id ASC")
    List<Subtopic> findBandedByCourseId(@Param("courseId") Integer courseId);

    @Query("SELECT s FROM Subtopic s WHERE s.course.id IN :courseIds AND s.band IS NOT NULL ORDER BY s.id ASC")
    List<Subtopic> findBandedByCourseIds(@Param("courseIds") List<Integer> courseIds);
}