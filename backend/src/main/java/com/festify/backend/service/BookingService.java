
package com.festify.backend.service;

import com.festify.backend.dto.BookingRequest;
import com.festify.backend.dto.BookingResponse;
import com.festify.backend.entity.Booking;
import com.festify.backend.entity.Event;
import com.festify.backend.entity.EventStatus;
import com.festify.backend.entity.TicketCategory;
import com.festify.backend.entity.User;
import com.festify.backend.repository.BookingRepository;
import com.festify.backend.repository.EventRepository;
import com.festify.backend.repository.TicketCategoryRepository;
import com.festify.backend.repository.UserRepository;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

@Service
public class BookingService {

    private final BookingRepository bookingRepository;
    private final EventRepository eventRepository;
    private final TicketCategoryRepository ticketCategoryRepository;
    private final UserRepository userRepository;

    public BookingService(
            BookingRepository bookingRepository,
            EventRepository eventRepository,
            TicketCategoryRepository ticketCategoryRepository,
            UserRepository userRepository) {

        this.bookingRepository = bookingRepository;
        this.eventRepository = eventRepository;
        this.ticketCategoryRepository = ticketCategoryRepository;
        this.userRepository = userRepository;
    }

    @Transactional
    public BookingResponse createBooking(
            BookingRequest request, String authenticatedEmail) {

        Event event = eventRepository.findById(request.getEventId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Event not found"));

        if (event.getStatus() != EventStatus.APPROVED) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Bookings are not available for this event");
        }

        TicketCategory category = ticketCategoryRepository
                .findByIdForUpdate(request.getTicketCategoryId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Ticket category not found"));

        if (!category.getEvent().getId().equals(event.getId())) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Ticket category does not belong to this event");
        }

        if (request.getQuantity() == null || request.getQuantity() < 1) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Invalid ticket quantity");
        }

        if (category.getAvailableSeats() < request.getQuantity()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Not enough tickets available");
        }

        User user = userRepository.findByEmail(
                authenticatedEmail.trim().toLowerCase())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Authenticated user not found"));

        BigDecimal unitPrice = category.getPrice();

        BigDecimal subtotal = unitPrice.multiply(
                BigDecimal.valueOf(request.getQuantity()));

        BigDecimal bookingFee = subtotal.multiply(
                new BigDecimal("0.04"))
                .setScale(2, RoundingMode.HALF_UP);

        BigDecimal totalAmount = subtotal.add(bookingFee);

        Booking booking = new Booking();

        booking.setUser(user);
        booking.setEvent(event);
        booking.setTicketCategoryName(category.getName());
        booking.setTicketCategory(category);
        booking.setQuantity(request.getQuantity());
        booking.setAttendeeName(request.getAttendeeName().trim());
        booking.setAttendeeEmail(user.getEmail());
        booking.setAttendeePhone(request.getAttendeePhone());
        booking.setPaymentMethod(request.getPaymentMethod());
        booking.setSubtotal(subtotal);
        booking.setBookingFee(bookingFee);
        booking.setTotalAmount(totalAmount);

        booking.setPaymentStatus("PENDING");
        booking.setStatus("PENDING");

        category.setAvailableSeats(
                category.getAvailableSeats() - request.getQuantity());

        ticketCategoryRepository.save(category);

        Booking savedBooking = bookingRepository.save(booking);

        return new BookingResponse(savedBooking);
    }

    @Transactional(readOnly = true)
    public List<BookingResponse> getMyBookings(String email) {

        if (email == null || email.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Email is required");
        }

        User user = userRepository.findByEmail(
                email.trim().toLowerCase())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "User not found"));

        return bookingRepository
                .findByUserIdOrderByCreatedAtDesc(user.getId())
                .stream()
                .map(BookingResponse::new)
                .toList();
    }

    @Transactional
    public BookingResponse cancelBooking(String bookingId, String email) {

        if (email == null || email.isBlank()) {
            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST, "Email is required");
        }

        Booking booking = bookingRepository.findByBookingId(bookingId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Booking not found"));

        if (booking.getUser() == null
                || !booking.getUser().getEmail().equalsIgnoreCase(email.trim())) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN, "You cannot cancel this booking");
        }

        if ("CANCELLED".equals(booking.getStatus())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT, "Booking is already cancelled");
        }

        if (!"PENDING".equals(booking.getPaymentStatus())
                || !"PENDING".equals(booking.getStatus())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Only unpaid pending bookings can be cancelled automatically");
        }

        if (booking.getTicketCategory() == null) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Ticket category reference is missing for this booking");
        }

        Long categoryId = booking.getTicketCategory().getId();

        TicketCategory category = ticketCategoryRepository
                .findByIdForUpdate(categoryId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Ticket category not found"));

        int updatedSeats = category.getAvailableSeats()
                + booking.getQuantity();

        category.setAvailableSeats(
                Math.min(updatedSeats, category.getTotalSeats()));

        ticketCategoryRepository.save(category);

        booking.setStatus("CANCELLED");

        Booking cancelledBooking = bookingRepository.save(booking);

        return new BookingResponse(cancelledBooking);
    }

    @Transactional
    public void cancelPendingBookingsForEvent(Long eventId) {

        List<Booking> bookings = bookingRepository.findByEvent_Id(eventId);

        // Validate every booking before making any changes.
        for (Booking booking : bookings) {

            // A booking already cancelled by its attendee needs no further action.
            if ("CANCELLED".equalsIgnoreCase(booking.getStatus())) {
                continue;
            }

            if (!"PENDING".equalsIgnoreCase(booking.getPaymentStatus())
                    || !"PENDING".equalsIgnoreCase(booking.getStatus())) {

                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Event has paid or non-pending active bookings. Manual review required.");
            }

            if (booking.getTicketCategory() == null) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Ticket category reference is missing.");
            }
        }

        // Cancel pending bookings and restore ticket availability.
        for (Booking booking : bookings) {

            if ("CANCELLED".equalsIgnoreCase(booking.getStatus())) {
                continue;
            }

            Long categoryId = booking.getTicketCategory().getId();

            TicketCategory category = ticketCategoryRepository
                    .findByIdForUpdate(categoryId)
                    .orElseThrow(() -> new ResponseStatusException(
                            HttpStatus.NOT_FOUND,
                            "Ticket category not found"));

            int updatedSeats = category.getAvailableSeats()
                    + booking.getQuantity();

            category.setAvailableSeats(
                    Math.min(updatedSeats, category.getTotalSeats()));

            ticketCategoryRepository.save(category);

            booking.setStatus("CANCELLED");
            bookingRepository.save(booking);
        }
    }
}
