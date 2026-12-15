# 04. PostgreSQL Query Optimization, Indexing & N+1 Prevention

**Subsystem:** Database Query Performance & ORM Efficiency  
**Target:** Neon PostgreSQL + Spring Data JPA (Hibernate 6)  
**Category:** Query Optimization, Execution Plans & Schema Verification

---

## 1. The N+1 Query Problem in Learning Platforms

The most common database performance trap in Spring Boot applications is the **N+1 Query Problem**.

### The Scenario:
When fetching a list of 20 courses for the catalog:
1. Query 1: `SELECT * FROM courses WHERE status = 'published' LIMIT 20;` (Fetches 20 courses).
2. Queries 2–21: For each course, Hibernate lazily queries:
   `SELECT * FROM lectures WHERE course_id = ?;` (20 individual queries).
3. Queries 22–41: For each course, Hibernate lazily queries:
   `SELECT * FROM reviews WHERE course_id = ?;` (Another 20 queries).

Instead of **1 single query**, the backend executes **41 database round trips** over the internet to Neon!

### The Solution in MySlate:
1. **Explicit JPQL JOIN FETCH:**
   ```java
   @Query("SELECT DISTINCT c FROM Course c " +
          "LEFT JOIN FETCH c.lectures " +
          "WHERE c.status = 'published'")
   List<Course> findAllPublishedWithLectures();
   ```
2. **Spring Data `@EntityGraph`:**
   ```java
   @EntityGraph(attributePaths = {"lectures", "instructor"})
   Optional<Course> findWithDetailsById(Long id);
   ```
3. **DTO Projection Queries (Fastest):**
   Select directly into lightweight DTOs without loading the entire entity into Hibernate's First-Level Cache:
   ```java
   @Query("SELECT new com.olp.dto.PublicCourseResponse(c.id, c.title, c.category, c.thumbnailUrl, u.name) " +
          "FROM Course c JOIN c.instructor u WHERE c.status = 'published'")
   Page<PublicCourseResponse> findCatalogSummaries(Pageable pageable);
   ```

---

## 2. Neon Database Index Verification

Indices reduce query execution time from $O(N)$ (sequential table scan) to $O(\log N)$ (B-Tree index scan).

All production indices are governed in [`db/02-indexes.sql`](file:///d:/Project/MySlate/db/02-indexes.sql):

| Index Name | Table & Columns | Purpose | Target Query |
| :--- | :--- | :--- | :--- |
| `idx_courses_status_category` | `courses(status, category)` | Composite index | Speeds up catalog filtering by category |
| `idx_lectures_course_order` | `lectures(course_id, order_index)`| Composite index | Instantly retrieves lecture playlist in order |
| `idx_enrollments_student` | `enrollments(student_id)` | Foreign Key index | Powers "My Courses" dashboard |
| `idx_lecture_progress_student`| `lecture_progress(student_id)` | Foreign Key index | Accelerates completion percentage calculation |
| `idx_reviews_course` | `reviews(course_id)` | Foreign Key index | Fast star-rating calculations |

---

## 3. Query Profiling with `EXPLAIN (ANALYZE, BUFFERS)`

To inspect how Neon PostgreSQL executes a query, run `EXPLAIN (ANALYZE, BUFFERS)` in Neon's SQL console:

```sql
EXPLAIN (ANALYZE, BUFFERS)
SELECT c.id, c.title, COUNT(l.id) AS lecture_count
FROM courses c
LEFT JOIN lectures l ON l.course_id = c.id
WHERE c.status = 'published'
GROUP BY c.id, c.title;
```

### What to Look For:
1. **`Index Scan` vs `Seq Scan`:** Ensure large tables (`lectures`, `users`, `enrollments`) use `Index Scan`. If you see `Seq Scan` on a table with more than 1,000 rows, a composite index is missing.
2. **`Buffers: shared hit=... read=...`:**
   * `shared hit`: Data found in PostgreSQL's RAM buffer cache (ultra fast, `< 0.1ms`).
   * `read`: Data fetched from disk/SSD (slower, `1ms - 10ms`).
3. **`Planning Time` vs `Execution Time`:** Execution time should be `< 15ms` for all standard platform reads.

---

## 4. `@Transactional(readOnly = true)` Best Practice

For all query methods that do not modify data (e.g. in `CourseCatalogService`, `MyCoursesService`):

```java
@Transactional(readOnly = true)
public CourseDetailResponse getCourseDetail(Long courseId) { ... }
```

### Performance Benefits:
1. **Disables Hibernate Dirty Checking:** Hibernate does not keep snapshot copies of entities in memory to check if fields changed before commit, reducing CPU overhead by 20–30%.
2. **Optimizes Connection Read Locking:** Informs PostgreSQL and connection pools that the transaction is read-only, allowing read-replica routing if multi-region databases are enabled.

