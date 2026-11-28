package com.eventsphere.show.repository;

import com.eventsphere.show.entity.ShowTicketType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ShowTicketTypeRepository extends JpaRepository<ShowTicketType, Long> {

    List<ShowTicketType> findByShow_ShowId(Long showId);

    Optional<ShowTicketType> findByShow_ShowIdAndTicketName(Long showId, String ticketName);

    Optional<ShowTicketType> findByTicketTypeIdAndShow_ShowId(Long ticketTypeId, Long showId);
}
