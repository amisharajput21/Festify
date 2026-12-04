
package com.festify.backend.controller;

import com.festify.backend.entity.Event;
import com.festify.backend.entity.EventStatus;
import com.festify.backend.entity.TicketCategory;
import com.festify.backend.entity.User;
import com.festify.backend.entity.EventDeletionRequest;
import com.festify.backend.entity.EventDeletionStatus;

import com.festify.backend.repository.EventRepository;
import com.festify.backend.repository.TicketCategoryRepository;
import com.festify.backend.repository.UserRepository;
import com.festify.backend.repository.BookingRepository;
import com.festify.backend.repository.EventDeletionRequestRepository;

import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.time.LocalDateTime;

@RestController
@RequestMapping("/api/v1/organizer/events")
@PreAuthorize("hasAuthority('ROLE_ORGANIZER')")
@CrossOrigin(origins = {
    "http://localhost:3000",
    "http://localhost:3001",
    "http://localhost:5173",
    "https://festify-iota.vercel.app"
})
public class OrganizerEventController {

    private final EventRepository eventRepository;
    private final TicketCategoryRepository ticketCategoryRepository;
    private final UserRepository userRepository;
    private final BookingRepository bookingRepository;
    private final EventDeletionRequestRepository eventDeletionRequestRepository;

    public OrganizerEventController(
            EventRepository eventRepository,
            TicketCategoryRepository ticketCategoryRepository,
            UserRepository userRepository,
            BookingRepository bookingRepository,
            EventDeletionRequestRepository eventDeletionRequestRepository) {

        this.eventRepository = eventRepository;
        this.ticketCategoryRepository = ticketCategoryRepository;
        this.userRepository = userRepository;
        this.bookingRepository = bookingRepository;
        this.eventDeletionRequestRepository = eventDeletionRequestRepository;
    }

    private User getOrganizer(Jwt jwt) {
        User user = userRepository.findByEmail(jwt.getSubject())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Organizer not found"));

        if (!"ROLE_ORGANIZER".equals(user.getRole())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "Organizer access required");
        }

        return user;
    }

    // Get organizer's events
    @GetMapping
    public List<Event> getMyEvents(@AuthenticationPrincipal Jwt jwt) {
        User organizer = getOrganizer(jwt);
        return eventRepository.findByOrganizer_Id(organizer.getId());
    }

    // Combined create-event and deletion request history for this organizer.
    @GetMapping("/requests")
    @Transactional(readOnly = true)
    public List<Map<String, Object>> getMyRequests(
            @AuthenticationPrincipal Jwt jwt) {

        User organizer = getOrganizer(jwt);
        List<Map<String, Object>> result = new ArrayList<>();

        for (Event event : eventRepository.findByOrganizer_Id(organizer.getId())) {
            Map<String, Object> item = new HashMap<>();
            item.put("requestId", "CREATE-" + event.getId());
            item.put("requestType", "CREATE_EVENT");
            item.put("eventId", event.getId());
            item.put("eventTitle", event.getTitle());
            item.put("city", event.getCity());
            item.put("venue", event.getVenue());
            item.put("requestedAt", event.getCreatedAt());
            item.put("reviewedAt", event.getReviewedAt());
            item.put("adminComment", event.getAdminComment());
            item.put("status", mapCreateStatus(event.getStatus()));
            result.add(item);
        }

        for (EventDeletionRequest request :
                eventDeletionRequestRepository
                        .findByOrganizer_IdOrderByRequestedAtDesc(organizer.getId())) {
            Event event = request.getEvent();
            Map<String, Object> item = new HashMap<>();
            item.put("requestId", "DELETE-" + request.getId());
            item.put("requestType", "DELETE_EVENT");
            item.put("eventId", event != null ? event.getId() : null);
            item.put("eventTitle", request.getEventTitle() != null
                    ? request.getEventTitle()
                    : event != null ? event.getTitle() : "Event");
            item.put("organizerName", request.getOrganizer().getName());
            item.put("city", request.getEventCity() != null
                    ? request.getEventCity()
                    : event != null ? event.getCity() : null);
            item.put("venue", request.getEventVenue() != null
                    ? request.getEventVenue()
                    : event != null ? event.getVenue() : null);
            item.put("requestedAt", request.getRequestedAt());
            item.put("reviewedAt", request.getReviewedAt());
            item.put("adminComment", request.getAdminComment());
            item.put("status", request.getStatus() == EventDeletionStatus.APPROVED
                    ? "ACCEPTED" : request.getStatus().name());
            result.add(item);
        }

        result.sort((left, right) -> {
            LocalDateTime leftDate = (LocalDateTime) left.get("requestedAt");
            LocalDateTime rightDate = (LocalDateTime) right.get("requestedAt");
            if (leftDate == null && rightDate == null) return 0;
            if (leftDate == null) return 1;
            if (rightDate == null) return -1;
            return rightDate.compareTo(leftDate);
        });
        return result;
    }

    private String mapCreateStatus(EventStatus status) {
        return switch (status) {
            case APPROVED -> "ACCEPTED";
            case CANCELLED -> "CANCELLED";
            case REJECTED -> "REJECTED";
            case PENDING -> "PENDING";
        };
    }

    // Create event
    @PostMapping
    @Transactional
    @ResponseStatus(HttpStatus.CREATED)
    public Event createEvent(
            @RequestBody Event request,
            @AuthenticationPrincipal Jwt jwt) {

        User organizer = getOrganizer(jwt);

        validateEventRequest(request);

        Event event = new Event();
        copyEventDetails(request, event);
        event.setOrganizer(organizer);
        event.setStatus(EventStatus.PENDING);

        Event savedEvent = eventRepository.save(event);

        TicketCategory category = new TicketCategory();
        category.setEvent(savedEvent);
        category.setName("General Admission");
        category.setDescription(
                "Standard entry ticket for " + savedEvent.getTitle());
        category.setPrice(BigDecimal.valueOf(savedEvent.getStartingPrice()));
        category.setTotalSeats(100);
        category.setAvailableSeats(100);

        ticketCategoryRepository.save(category);

        return savedEvent;
    }

    // Update organizer's event
    @PutMapping("/{id}")
    @Transactional
    public Event updateEvent(
            @PathVariable Long id,
            @RequestBody Event request,
            @AuthenticationPrincipal Jwt jwt) {

        User organizer = getOrganizer(jwt);

        Event event = eventRepository
                .findByIdAndOrganizer_Id(id, organizer.getId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Your event not found"));

        if (event.getStatus() == EventStatus.CANCELLED) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "A cancelled event cannot be edited");
        }

        validateEventRequest(request);
        copyEventDetails(request, event);

        // A rejected event can be edited and resubmitted for admin review.
        if (event.getStatus() == EventStatus.REJECTED) {
            event.setStatus(EventStatus.PENDING);
            event.setReviewedAt(null);
            event.setAdminComment(null);
        }

        return eventRepository.save(event);
    }

    // Submit event deletion request to admin
    @PostMapping("/{id}/deletion-request")
    @Transactional
    @ResponseStatus(HttpStatus.CREATED)
    public EventDeletionRequest requestEventDeletion(
            @PathVariable Long id,
            @AuthenticationPrincipal Jwt jwt) {

        User organizer = getOrganizer(jwt);

        Event event = eventRepository
                .findByIdAndOrganizer_Id(id, organizer.getId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Your event not found"));

        if (event.getStatus() == EventStatus.CANCELLED) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "This event is already cancelled");
        }

        List<EventDeletionRequest> existingRequests =
                eventDeletionRequestRepository.findAllByEvent_IdAndStatus(
                        id, EventDeletionStatus.PENDING);

        if (!existingRequests.isEmpty()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "A deletion request is already pending for this event");
        }

        EventDeletionRequest deletionRequest = new EventDeletionRequest();

        deletionRequest.setEvent(event);
        deletionRequest.setOrganizer(organizer);
        deletionRequest.setStatus(EventDeletionStatus.PENDING);

        // Save event details as a permanent history snapshot
        deletionRequest.setEventTitle(event.getTitle());
        deletionRequest.setEventCity(event.getCity());
        deletionRequest.setEventVenue(event.getVenue());
        deletionRequest.setEventDate(event.getEventDate());

        return eventDeletionRequestRepository.save(deletionRequest);
    }

    private void validateEventRequest(Event request) {
        if (request.getTitle() == null || request.getTitle().isBlank()
                || request.getCity() == null || request.getCity().isBlank()
                || request.getVenue() == null || request.getVenue().isBlank()
                || request.getEventDate() == null
                || request.getStartingPrice() == null
                || request.getStartingPrice() < 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Event title, city, venue, date and a valid price are required");
        }
    }

    // Copy event details
    private void copyEventDetails(Event source, Event target) {
        target.setTitle(source.getTitle());
        target.setDescription(source.getDescription());
        target.setCategory(source.getCategory());
        target.setCity(source.getCity());
        target.setVenue(source.getVenue());
        target.setEventDate(source.getEventDate());
        target.setStartingPrice(source.getStartingPrice());
        target.setImageUrl(source.getImageUrl());
        target.setFeatured(source.isFeatured());
    }
}
