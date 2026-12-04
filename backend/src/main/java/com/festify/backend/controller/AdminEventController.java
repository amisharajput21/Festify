
package com.festify.backend.controller;

import com.festify.backend.entity.Event;
import com.festify.backend.entity.EventStatus;
import com.festify.backend.entity.EventDeletionRequest;
import com.festify.backend.entity.EventDeletionStatus;
import com.festify.backend.entity.TicketCategory;

import com.festify.backend.repository.EventRepository;
import com.festify.backend.repository.TicketCategoryRepository;
import com.festify.backend.repository.BookingRepository;
import com.festify.backend.repository.EventDeletionRequestRepository;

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
    private final TicketCategoryRepository ticketCategoryRepository;
    private final BookingRepository bookingRepository;
    private final EventDeletionRequestRepository eventDeletionRequestRepository;

    public AdminEventController(
            EventRepository eventRepository,
            TicketCategoryRepository ticketCategoryRepository,
            BookingRepository bookingRepository,
            EventDeletionRequestRepository eventDeletionRequestRepository) {

        this.eventRepository = eventRepository;
        this.ticketCategoryRepository = ticketCategoryRepository;
        this.bookingRepository = bookingRepository;
        this.eventDeletionRequestRepository = eventDeletionRequestRepository;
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

    // Preserve all deletion request history before deleting an event
    private void preserveDeletionHistory(Event event) {

        List<EventDeletionRequest> requests =
                eventDeletionRequestRepository.findByEvent_Id(event.getId());

        LocalDateTime now = LocalDateTime.now();

        for (EventDeletionRequest request : requests) {

            request.setEventTitle(event.getTitle());
            request.setEventCity(event.getCity());
            request.setEventVenue(event.getVenue());
            request.setEventDate(event.getEventDate());

            request.setEvent(null);

            if (request.getStatus() == EventDeletionStatus.PENDING) {
                request.setStatus(EventDeletionStatus.APPROVED);
                request.setReviewedAt(now);
            }
        }

        eventDeletionRequestRepository.saveAll(requests);
    }

    // Approve deletion request and preserve history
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

        Long eventId = event.getId();

        if (bookingRepository.existsByEventId(eventId)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Event has bookings and cannot be deleted");
        }

        preserveDeletionHistory(event);

        List<TicketCategory> categories =
                ticketCategoryRepository.findByEventId(eventId);

        ticketCategoryRepository.deleteAll(categories);

        eventRepository.delete(event);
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

    // Direct admin deletion
    @DeleteMapping("/{id}")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteEvent(@PathVariable Long id) {

        Event event = eventRepository.findById(id)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Event not found"));

        if (bookingRepository.existsByEventId(id)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Event cannot be deleted because bookings exist");
        }

        preserveDeletionHistory(event);

        List<TicketCategory> categories =
                ticketCategoryRepository.findByEventId(id);

        ticketCategoryRepository.deleteAll(categories);

        eventRepository.delete(event);
    }
}
