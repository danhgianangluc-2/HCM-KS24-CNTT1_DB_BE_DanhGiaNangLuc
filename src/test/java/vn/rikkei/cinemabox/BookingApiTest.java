package vn.rikkei.cinemabox;

import java.util.Map;
import java.util.Set;
import java.util.HashSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataIntegrityViolationException;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

class BookingApiTest extends BookingTestSupport {
    @Test
    void standardBookingPersistsAndReturnsExactContract() throws Exception {
        var result = book(standard, showtime, 2);
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        var response = json(result);
        Set<String> names = new HashSet<>();
        response.fieldNames().forEachRemaining(names::add);
        assertThat(names).containsExactlyInAnyOrder("id", "customerId", "showtimeId", "quantity",
                "totalAmount", "status", "paymentRef", "createdAt");
        assertThat(response.get("customerId").asLong()).isEqualTo(standard);
        assertThat(response.get("showtimeId").asLong()).isEqualTo(showtime);
        assertThat(response.get("quantity").asInt()).isEqualTo(2);
        assertThat(response.get("totalAmount").asLong()).isEqualTo(160000);
        assertThat(response.get("status").asText()).isEqualTo("CONFIRMED");
        assertThat(response.get("paymentRef").asText()).matches("PAY-[0-9A-F]{8}");
        assertThat(response.get("createdAt").asText()).matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}");
        var row = jdbc.queryForMap("select * from bookings where id=?", response.get("id").asLong());
        assertThat(((Number) row.get("total_amount")).longValue()).isEqualTo(160000);
        assertThat(((Number) row.get("quantity")).intValue()).isEqualTo(2);
        assertThat(((Number) row.get("customer_id")).longValue()).isEqualTo(standard);
        assertThat(row.get("status")).isEqualTo("CONFIRMED");
        assertThat(row.get("payment_ref")).isEqualTo(response.get("paymentRef").asText());
        assertThat(seats(showtime)).isEqualTo(18);
        invariant(showtime, 20);
    }

    @Test
    void goldDiscountFloorsFractionalDong() throws Exception {
        configure(showtime, 20, 80001);
        var result = book(gold, showtime, 3);
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        assertThat(json(result).get("totalAmount").asLong()).isEqualTo(228002);
        assertThat(jdbc.queryForObject("select total_amount from bookings where showtime_id=?", Long.class, showtime))
                .isEqualTo(228002);
        invariant(showtime, 20);
    }

    @Test
    void exactRemainingSeatsSucceedThenExcessDoesNotChangeData() throws Exception {
        configure(showtime, 3, 80000);
        assertThat(book(standard, showtime, 3).getResponse().getStatus()).isEqualTo(201);
        error(book(standard, showtime, 1), 409, "NOT_ENOUGH_SEATS");
        assertThat(bookingCount(showtime)).isEqualTo(1);
        invariant(showtime, 3);
    }

    @Test
    void insufficientSeatsDoNotChangeData() throws Exception {
        configure(showtime, 2, 80000);
        error(book(standard, showtime, 3), 409, "NOT_ENOUGH_SEATS");
        assertThat(bookingCount(showtime)).isZero();
        invariant(showtime, 2);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, 6})
    void invalidQuantityIsFieldValidationError(int quantity) throws Exception {
        var result = book(standard, showtime, quantity);
        error(result, 400, "VALIDATION_FAILED");
        assertThat(json(result).get("details").get(0).get("field").asText()).isEqualTo("quantity");
        assertThat(bookingCount(showtime)).isZero();
        invariant(showtime, 20);
    }

    @ParameterizedTest
    @ValueSource(strings = {"customerId", "showtimeId", "quantity"})
    void missingRequiredFieldIsNamed(String field) throws Exception {
        var request = new java.util.HashMap<String, Object>(Map.of(
                "customerId", standard, "showtimeId", showtime, "quantity", 1));
        request.remove(field);
        var result = body(request);
        error(result, 400, "VALIDATION_FAILED");
        assertThat(json(result).get("details").get(0).get("field").asText()).isEqualTo(field);
        assertThat(bookingCount(showtime)).isZero();
        invariant(showtime, 20);
    }

    @Test
    void nullFieldsAreAllReported() throws Exception {
        var result = mvc.perform(post("/api/bookings").contentType("application/json")
                .content("{\"customerId\":null,\"showtimeId\":null,\"quantity\":null}")).andReturn();
        error(result, 400, "VALIDATION_FAILED");
        Set<String> fields = new HashSet<>();
        json(result).get("details").forEach(d -> fields.add(d.get("field").asText()));
        assertThat(fields).containsExactlyInAnyOrder("customerId", "showtimeId", "quantity");
        assertThat(bookingCount(showtime)).isZero();
        invariant(showtime, 20);
    }

    @Test
    void absentCustomerAndShowtimeReturn404() throws Exception {
        error(book(Long.MAX_VALUE, showtime, 1), 404, "NOT_FOUND");
        error(book(standard, Long.MAX_VALUE, 1), 404, "NOT_FOUND");
        assertThat(bookingCount(showtime)).isZero();
        invariant(showtime, 20);
    }

    @Test
    void rejectedPaymentRollsBackAndFollowingBookingWorks() throws Exception {
        configure(showtime, 5, 250000);
        error(book(standard, showtime, 5), 402, "PAYMENT_FAILED");
        assertThat(seats(showtime)).isEqualTo(5);
        assertThat(bookingCount(showtime)).isZero();
        invariant(showtime, 5);
        assertThat(book(standard, showtime, 4).getResponse().getStatus()).isEqualTo(201);
        invariant(showtime, 5);
    }

    @Test
    void cancelReturnsSeatsOnceAndPreservesPaymentInformation() throws Exception {
        var created = json(book(standard, showtime, 2));
        long id = created.get("id").asLong();
        var result = cancel(id);
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        var cancelled = json(result);
        assertThat(cancelled.get("status").asText()).isEqualTo("CANCELLED");
        ((com.fasterxml.jackson.databind.node.ObjectNode) created).put("status", "CANCELLED");
        assertThat(cancelled).isEqualTo(created);
        error(cancel(id), 409, "INVALID_STATE");
        assertThat(jdbc.queryForObject("select status from bookings where id=?", String.class, id)).isEqualTo("CANCELLED");
        assertThat(seats(showtime)).isEqualTo(20);
        invariant(showtime, 20);
    }

    @Test
    void cancelMissingBookingReturns404() throws Exception {
        error(cancel(Long.MAX_VALUE), 404, "NOT_FOUND");
        invariant(showtime, 20);
    }

    @Test
    void databaseRejectsNegativeSeats() {
        assertThatThrownBy(() -> jdbc.update("update showtimes set available_seats=-1 where id=?", showtime))
                .isInstanceOf(DataIntegrityViolationException.class);
        invariant(showtime, 20);
    }

    @Test
    void malformedJsonAndWrongPathTypeUseApiError() throws Exception {
        error(mvc.perform(post("/api/bookings").contentType("application/json").content("{")).andReturn(),
                400, "BAD_REQUEST");
        error(mvc.perform(post("/api/bookings/no-number/cancel")).andReturn(), 400, "BAD_REQUEST");
    }
}
