
package com.festify.backend.repository;

import com.festify.backend.entity.Booking;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface BookingRepository extends JpaRepository<Booking, Long> {

    Optional<Booking> findByBookingId(String bookingId);

    List<Booking> findByUserIdOrderByCreatedAtDesc(Long userId);

    List<Booking> findByAttendeeEmailIgnoreCaseOrderByCreatedAtDesc(
            String attendeeEmail);

    boolean existsByEventId(Long eventId);

    // Get all bookings associated with an event
    List<Booking> findByEvent_Id(Long eventId);

    // Check whether an event has successful payments
    boolean existsByEvent_IdAndPaymentStatusIgnoreCase(
            Long eventId, String paymentStatus);

    @Modifying
    @Query("UPDATE Booking b SET b.status = :status WHERE b.bookingId = :bookingId")
    int updateStatus(
            @Param("bookingId") String bookingId,
            @Param("status") String status);
}
