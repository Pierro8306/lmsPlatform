package pierro.lmsPlatform.repository.problem;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import pierro.lmsPlatform.entity.problem.Problem;

public interface ProblemRepository extends JpaRepository<Problem,Long> {
    // Kiểm tra slug đã tồn tại chưa
    boolean existsBySlug(String slug);

    // Kiểm tra tiêu đề đã tồn tại chưa
    boolean existsByTitle(String title);

    boolean existsByTitleAndIdNot(String title, Long id);

    // Tìm bài tập theo slug
    Optional<Problem> findBySlug(String slug);

    // Lấy các bài tập đã công khai thuộc một nhóm học viên
    List<Problem> findByPublishedTrueAndGroups_Id(Long groupId);

    @Query("select distinct p from Problem p left join p.groups g " +
            "where p.published = true " +
            "and (p.groups is empty or (:groupId is not null and g.id = :groupId))")
    List<Problem> findAvailableForGroup(@Param("groupId") Long groupId);
}
