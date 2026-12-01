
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
import java.util.Optional;

@RestController
@RequestMapping("/api/v1/organizer/events")
@PreAuthorize("hasAuthority('ROLE_ORGANIZER')")
@CrossOrigin(origins = {
    "http://localhost:3000",
    "http://localhost:3001",
    "http://localhost:5173"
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

    // Create event
    @PostMapping
    @Transactional
    @ResponseStatus(HttpStatus.CREATED)
    public Event createEvent(
            @RequestBody Event request,
            @AuthenticationPrincipal Jwt jwt) {

        User organizer = getOrganizer(jwt);

        if (request.getStartingPrice() == null
                || request.getStartingPrice() < 0) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Valid starting price is required");
        }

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

        copyEventDetails(request, event);

        return eventRepository.save(event);
    }

    // Direct deletion (kept temporarily until frontend is switched)
    @DeleteMapping("/{id}")
    @Transactional
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteEvent(
            @PathVariable Long id,
            @AuthenticationPrincipal Jwt jwt) {

        User organizer = getOrganizer(jwt);

        Event event = eventRepository
                .findByIdAndOrganizer_Id(id, organizer.getId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Your event not found"));

        if (bookingRepository.existsByEventId(id)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "This event cannot be deleted because bookings exist");
        }

        List<TicketCategory> categories =
                ticketCategoryRepository.findByEventId(id);

        ticketCategoryRepository.deleteAll(categories);
        eventRepository.delete(event);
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

        Optional<EventDeletionRequest> existingRequest =
                eventDeletionRequestRepository.findByEvent_IdAndStatus(
                        id, EventDeletionStatus.PENDING);

        if (existingRequest.isPresent()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "A deletion request is already pending for this event");
        }

        EventDeletionRequest deletionRequest = new EventDeletionRequest();
        deletionRequest.setEvent(event);
        deletionRequest.setOrganizer(organizer);
        deletionRequest.setStatus(EventDeletionStatus.PENDING);

        return eventDeletionRequestRepository.save(deletionRequest);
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
