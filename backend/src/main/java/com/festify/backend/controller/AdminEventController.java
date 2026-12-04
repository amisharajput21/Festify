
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

    // Preserve deletion request history without deleting event references
    private void preserveDeletionHistory(Event event) {

        List<EventDeletionRequest> requests =
                eventDeletionRequestRepository.findByEvent_Id(event.getId());

        LocalDateTime now = LocalDateTime.now();

        for (EventDeletionRequest deletionRequest : requests) {

            deletionRequest.setEventTitle(event.getTitle());
            deletionRequest.setEventCity(event.getCity());
            deletionRequest.setEventVenue(event.getVenue());
            deletionRequest.setEventDate(event.getEventDate());

            if (deletionRequest.getStatus()
                    == EventDeletionStatus.PENDING) {

                deletionRequest.setStatus(EventDeletionStatus.APPROVED);
                deletionRequest.setReviewedAt(now);
            }
        }

        eventDeletionRequestRepository.saveAll(requests);
    }

    // Approve deletion request by cancelling the event safely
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
                    HttpStatus.NOT_FOUND, "Requested event not found");
        }

        // Cancel unpaid pending bookings and restore ticket seats.
        // If any booking is paid or non-pending, the transaction is rejected.
        bookingService.cancelPendingBookingsForEvent(event.getId());

        // Keep the event and ticket categories in the database.
        event.setStatus(EventStatus.CANCELLED);
        eventRepository.save(event);

        // Preserve all linked deletion requests and their snapshots.
        preserveDeletionHistory(event);
    }

    // Reject deletion request
    @PutMapping("/deletion-requests/{requestId}/reject")
    @Transactional
    public EventDeletionRequest rejectDeletionRequest(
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

        request.setStatus(EventDeletionStatus.REJECTED);
        request.setReviewedAt(LocalDateTime.now());

        return eventDeletionRequestRepository.save(request);
    }

    // Direct admin deletion now safely cancels the event instead
    // of permanently deleting records.
    @DeleteMapping("/{id}")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteEvent(@PathVariable Long id) {

        Event event = eventRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Event not found"));

        bookingService.cancelPendingBookingsForEvent(id);

        event.setStatus(EventStatus.CANCELLED);
        eventRepository.save(event);

        preserveDeletionHistory(event);
    }
}
