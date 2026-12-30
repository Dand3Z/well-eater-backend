package pl.well_eater.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import pl.well_eater.model.FoodCategory;
import pl.well_eater.model.FoodEntity;
import pl.well_eater.model.FoodType;

import java.util.Optional;

public interface FoodRepository extends JpaRepository<FoodEntity, Long> {
    Page<FoodEntity> findAllByToDeleteFalseAndArchivedFalse(Pageable pageable);
    Page<FoodEntity> findAllByCategoryAndToDeleteFalseAndArchivedFalse(FoodCategory category, Pageable pageable);
    Page<FoodEntity> findAllByTypeAndToDeleteFalseAndArchivedFalse(FoodType type, Pageable pageable);
    Page<FoodEntity> findAllByCategoryAndTypeAndToDeleteFalseAndArchivedFalse(FoodCategory category, FoodType type, Pageable pageable);
    Page<FoodEntity> findAllByNameContainingIgnoreCaseAndToDeleteFalseAndArchivedFalse(String partialName, Pageable pageable);
    Page<FoodEntity> findAllByAddedByAndToDeleteFalseAndArchivedFalse(String addedBy, Pageable pageable);
    Page<FoodEntity> findAllByToDeleteTrueAndArchivedFalse(Pageable pageable);

    /** For adding to a meal: the product cannot be changed or archived until the transaction ends. */
    @Lock(LockModeType.PESSIMISTIC_READ)
    @Query("SELECT f FROM FoodEntity f WHERE f.id = :id")
    Optional<FoodEntity> findForUse(@Param("id") long id);

    /** For changes: every column is written back, so an older copy could undo archiving. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT f FROM FoodEntity f WHERE f.id = :id")
    Optional<FoodEntity> findForChange(@Param("id") long id);

    @Modifying
    @Query("UPDATE FoodEntity f SET f.addedBy = :newAuthor WHERE f.addedBy = :author")
    void changeAuthor(@Param("author") String author, @Param("newAuthor") String newAuthor);
}
