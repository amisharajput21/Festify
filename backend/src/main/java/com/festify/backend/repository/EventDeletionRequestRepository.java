
package com.festify.backend.repository;

import com.festify.backend.entity.EventDeletionRequest;
import com.festify.backend.entity.EventDeletionStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface EventDeletionRequestRepository
        extends JpaRepository<EventDeletionRequest, Long> {

    List<EventDeletionRequest> findByStatus(EventDeletionStatus status);

    Optional<EventDeletionRequest> findByEvent_IdAndStatus(
            Long eventId,
            EventDeletionStatus status
    );

    List<EventDeletionRequest> findByEvent_Id(Long eventId);

    List<EventDeletionRequest> findByOrganizer_Id(Long organizerId);
}
