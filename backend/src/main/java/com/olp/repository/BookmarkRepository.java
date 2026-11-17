package com.olp.repository;

import com.olp.entity.Bookmark;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface BookmarkRepository extends JpaRepository<Bookmark, Integer> {

    /** Which of the given courses the student has bookmarked, in one query. */
    @Query("SELECT b.courseId FROM Bookmark b WHERE b.studentId = :studentId AND b.courseId IN :courseIds")
    List<Integer> findBookmarkedCourseIds(@Param("studentId") Integer studentId,
                                          @Param("courseIds") Collection<Integer> courseIds);

    boolean existsByStudentIdAndCourseId(Integer studentId, Integer courseId);

    Optional<Bookmark> findByStudentIdAndCourseId(Integer studentId, Integer courseId);

    void deleteByStudentIdAndCourseId(Integer studentId, Integer courseId);
}