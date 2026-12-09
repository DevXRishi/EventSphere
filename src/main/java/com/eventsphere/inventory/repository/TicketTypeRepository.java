package com.eventsphere.inventory.repository;

import com.eventsphere.show.entity.ShowTicketType;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface TicketTypeRepository extends JpaRepository<ShowTicketType, Long> {

    interface ShowAllocatedQuantityProjection {
        Long getShowId();

        long getTotalAllocated();
    }

    @Query("SELECT COUNT(t) > 0 FROM ShowTicketType t WHERE t.show.showId = :showId AND LOWER(t.ticketName) = LOWER(:ticketName)")
    boolean existsByShow_ShowIdAndTicketNameIgnoreCase(@Param("showId") Long showId, @Param("ticketName") String ticketName);

    @Query("SELECT COUNT(t) > 0 FROM ShowTicketType t WHERE t.show.showId = :showId AND LOWER(t.ticketName) = LOWER(:ticketName) AND t.ticketTypeId <> :ticketTypeId")
    boolean existsByShow_ShowIdAndTicketNameIgnoreCaseAndTicketTypeIdNot(@Param("showId") Long showId,
                                                                         @Param("ticketName") String ticketName,
                                                                         @Param("ticketTypeId") Long ticketTypeId);

    List<ShowTicketType> findByShow_ShowIdOrderByPriceAscTicketTypeIdAsc(Long showId);

    List<ShowTicketType> findByShow_ShowIdAndActiveTrueOrderByPriceAscTicketTypeIdAsc(Long showId);

    Optional<ShowTicketType> findByTicketTypeIdAndShow_ShowId(Long ticketTypeId, Long showId);

    Optional<ShowTicketType> findByTicketTypeIdAndShow_ShowIdAndActiveTrue(Long ticketTypeId, Long showId);

    @Query("SELECT COALESCE(SUM(t.totalQuantity), 0) FROM ShowTicketType t WHERE t.show.showId = :showId")
    long sumTotalQuantityByShowId(@Param("showId") Long showId);

    @Query("SELECT COALESCE(SUM(t.totalQuantity), 0) FROM ShowTicketType t WHERE t.show.showId = :showId AND t.ticketTypeId <> :ticketTypeId")
    long sumTotalQuantityByShowIdExcluding(@Param("showId") Long showId, @Param("ticketTypeId") Long ticketTypeId);

    @Query("SELECT t.show.showId AS showId, COALESCE(SUM(t.totalQuantity), 0) AS totalAllocated " +
            "FROM ShowTicketType t " +
            "WHERE t.show.showId IN :showIds " +
            "GROUP BY t.show.showId")
    List<ShowAllocatedQuantityProjection> sumTotalQuantityByShowIds(@Param("showIds") Collection<Long> showIds);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM ShowTicketType t WHERE t.ticketTypeId = :ticketTypeId AND t.show.showId = :showId")
    Optional<ShowTicketType> findByIdAndShowIdWithLock(@Param("ticketTypeId") Long ticketTypeId,
                                                       @Param("showId") Long showId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM ShowTicketType t WHERE t.show.showId = :showId AND t.ticketTypeId IN :ticketTypeIds ORDER BY t.ticketTypeId ASC")
    List<ShowTicketType> findAllByShowIdAndIdsOrderByIdAscWithLock(@Param("showId") Long showId,
                                                                   @Param("ticketTypeIds") Collection<Long> ticketTypeIds);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT t FROM ShowTicketType t WHERE t.show.showId = :showId ORDER BY t.ticketTypeId ASC")
    List<ShowTicketType> findAllByShowIdOrderByIdAscWithLock(@Param("showId") Long showId);
}
