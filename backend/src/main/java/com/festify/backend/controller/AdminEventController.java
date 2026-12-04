
package com.festify.backend.controller;

import com.festify.backend.entity.Event;
import com.festify.backend.entity.EventStatus;
import com.festify.backend.entity.EventDeletionRequest;
import com.festify.backend.entity.EventDeletionStatus;
import com.festify.backend.repository.EventRepository;
import com.festify.backend.repository.EventDeletionRequestRepository;
import com.festify.backend.service.BookingService;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.stream.Stream;

@RestController
@RequestMapping("/api/v1/admin/events")
@PreAuthorize("hasAuthority('ROLE_ADMIN')")
public class AdminEventController {

    private final EventRepository eventRepository;
    private final EventDeletionRequestRepository eventDeletionRequestRepository;
    private final BookingService bookingService;

    public AdminEventController(
            EventRepository eventRepository,
            EventDeletionRequestRepository eventDeletionRequestRepository,
            BookingService bookingService) {

        this.eventRepository = eventRepository;
        this.eventDeletionRequestRepository = eventDeletionRequestRepository;
        this.bookingService = bookingService;
    }

    @GetMapping("/pending")
    public List<Event> getPendingEvents() {
        return eventRepository.findByStatus(EventStatus.PENDING);
    }

    @PutMapping("/{id}/approve")
    public Event approveEvent(@PathVariable Long id) {

        Event event = eventRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Event not found"));

        if (event.getStatus() != EventStatus.PENDING) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Only pending events can be approved");
        }

        event.setStatus(EventStatus.APPROVED);
        event.setReviewedAt(LocalDateTime.now());
        event.setAdminComment(null);

        return eventRepository.save(event);
    }

    @PutMapping("/{id}/reject")
    public Event rejectEvent(@PathVariable Long id) {

        Event event = eventRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Event not found"));

        if (event.getStatus() != EventStatus.PENDING) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Only pending events can be rejected");
        }

        event.setStatus(EventStatus.REJECTED);
        event.setReviewedAt(LocalDateTime.now());

        return eventRepository.save(event);
    }

    // Convert deletion request into dashboard response
    private Map<String, Object> toDeletionRequestMap(
            EventDeletionRequest request) {

        Map<String, Object> data = new HashMap<>();

        Event event = request.getEvent();

        data.put("requestId", request.getId());
        data.put("eventId", event != null ? event.getId() : null);

        data.put(
                "eventTitle",
                request.getEventTitle() != null
                        ? request.getEventTitle()
                        : event != null ? event.getTitle() : null
        );

        data.put(
                "eventCity",
                request.getEventCity() != null
                        ? request.getEventCity()
                        : event != null ? event.getCity() : null
        );

        data.put(
                "eventVenue",
                request.getEventVenue() != null
                        ? request.getEventVenue()
                        : event != null ? event.getVenue() : null
        );

        data.put(
                "eventDate",
                request.getEventDate() != null
                        ? request.getEventDate()
                        : event != null ? event.getEventDate() : null
        );

        data.put("organizerName", request.getOrganizer() != null
                ? request.getOrganizer().getName() : null);

        data.put("organizerEmail", request.getOrganizer() != null
                ? request.getOrganizer().getEmail() : null);

        data.put("reason", request.getReason());
        data.put("requestedAt", request.getRequestedAt());
        data.put("reviewedAt", request.getReviewedAt());
        data.put("status", request.getStatus().name());
        data.put("adminComment", request.getAdminComment());

        return data;
    }

    // Get pending deletion requests
    @GetMapping("/deletion-requests/pending")
    @Transactional(readOnly = true)
    public List<Map<String, Object>> getPendingDeletionRequests() {

        List<EventDeletionRequest> requests =
                eventDeletionRequestRepository.findByStatus(
                        EventDeletionStatus.PENDING);

        return requests.stream()
                .map(this::toDeletionRequestMap)
                .toList();
    }

    // Get approved and rejected deletion history
    @GetMapping("/deletion-requests/history")
    @Transactional(readOnly = true)
    public List<Map<String, Object>> getDeletionRequestHistory() {

        List<EventDeletionRequest> approved =
                eventDeletionRequestRepository.findByStatus(
                        EventDeletionStatus.APPROVED);

        List<EventDeletionRequest> rejected =
                eventDeletionRequestRepository.findByStatus(
                        EventDeletionStatus.REJECTED);

        return Stream.concat(approved.stream(), rejected.stream())
                .sorted((a, b) -> {
                    LocalDateTime dateA = a.getReviewedAt();
                    LocalDateTime dateB = b.getReviewedAt();

                    if (dateA == null && dateB == null) return 0;
                    if (dateA == null) return 1;
                    if (dateB == null) return -1;

                    return dateB.compareTo(dateA);
                })
                .map(this::toDeletionRequestMap)
                .toList();
    }

    // Store event details on the selected request only
    private void snapshotDeletionRequest(
            EventDeletionRequest request, Event event) {

        request.setEventTitle(event.getTitle());
        request.setEventCity(event.getCity());
        request.setEventVenue(event.getVenue());
        request.setEventDate(event.getEventDate());
    }

    // Approve only the selected deletion request
    @PutMapping("/deletion-requests/{requestId}/approve")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void approveDeletionRequest(@PathVariable Long requestId) {

        EventDeletionRequest request =
                eventDeletionRequestRepository.findById(requestId)
                        .orElseThrow(() -> new ResponseStatusException(
                                HttpStatus.NOT_FOUND,
                                "Deletion request not found"));

        if (request.getStatus() != EventDeletionStatus.PENDING) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "This deletion request has already been reviewed");
        }

        Event event = request.getEvent();

        if (event == null) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Requested event not found");
        }

        // Cancel bookings and restore seats only if event is not
        // already cancelled. This prevents duplicate seat restoration.
        if (event.getStatus() != EventStatus.CANCELLED) {

            bookingService.cancelPendingBookingsForEvent(event.getId());

            event.setStatus(EventStatus.CANCELLED);
            event.setReviewedAt(LocalDateTime.now());

            eventRepository.save(event);
        }

        // Update only this selected deletion request.
        snapshotDeletionRequest(request, event);
        request.setStatus(EventDeletionStatus.APPROVED);
        request.setReviewedAt(LocalDateTime.now());

        eventDeletionRequestRepository.save(request);
    }

    // Reject only the selected request
    @PutMapping("/deletion-requests/{requestId}/reject")
    @Transactional
    public Map<String, Object> rejectDeletionRequest(
            @PathVariable Long requestId) {

        EventDeletionRequest request =
                eventDeletionRequestRepository.findById(requestId)
                        .orElseThrow(() -> new ResponseStatusException(
                                HttpStatus.NOT_FOUND,
                                "Deletion request not found"));

        if (request.getStatus() != EventDeletionStatus.PENDING) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "This deletion request has already been reviewed");
        }

        Event event = request.getEvent();

        if (event != null) {
            snapshotDeletionRequest(request, event);
        }

        request.setStatus(EventDeletionStatus.REJECTED);
        request.setReviewedAt(LocalDateTime.now());

        EventDeletionRequest saved =
                eventDeletionRequestRepository.save(request);

        return toDeletionRequestMap(saved);
    }

    // Direct admin deletion safely cancels event instead of
    // permanently deleting event and booking records.
    @DeleteMapping("/{id}")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteEvent(@PathVariable Long id) {

        Event event = eventRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Event not found"));

        if (event.getStatus() != EventStatus.CANCELLED) {
            bookingService.cancelPendingBookingsForEvent(id);

            event.setStatus(EventStatus.CANCELLED);
            event.setReviewedAt(LocalDateTime.now());

            eventRepository.save(event);
        }
    }
}
