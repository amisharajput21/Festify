
package com.festify.backend.repository;

import com.festify.backend.entity.EventDeletionRequest;
import com.festify.backend.entity.EventDeletionStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface EventDeletionRequestRepository
        extends JpaRepository<EventDeletionRequest, Long> {

    List<EventDeletionRequest> findByStatus(EventDeletionStatus status);

    List<EventDeletionRequest> findAllByEvent_IdAndStatus(
            Long eventId,
            EventDeletionStatus status
    );

    List<EventDeletionRequest> findByEvent_Id(Long eventId);

    List<EventDeletionRequest> findByOrganizer_Id(Long organizerId);

    List<EventDeletionRequest> findByOrganizer_IdOrderByRequestedAtDesc(Long organizerId);
}
