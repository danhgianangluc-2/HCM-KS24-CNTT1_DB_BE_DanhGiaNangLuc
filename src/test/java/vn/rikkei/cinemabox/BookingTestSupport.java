package vn.rikkei.cinemabox;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.simple.SimpleJdbcInsert;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** Không có @Transactional trên test: mọi assertion JDBC đọc kết quả sau commit/rollback. */
@SpringBootTest
@AutoConfigureMockMvc
abstract class BookingTestSupport {
    @Autowired protected MockMvc mvc;
    @Autowired protected JdbcTemplate jdbc;
    @Autowired protected ObjectMapper mapper;
    protected long standard, gold, showtime, otherShowtime;

    @BeforeEach
    void fixtures() {
        standard = customer("STANDARD");
        gold = customer("GOLD");
        showtime = showtime();
        otherShowtime = showtime();
    }

    private long customer(String level) {
        return new SimpleJdbcInsert(jdbc).withTableName("customers").usingGeneratedKeyColumns("id")
                .usingColumns("full_name", "email", "member_level")
                .executeAndReturnKey(Map.of("full_name", "Booking test", "email",
                        java.util.UUID.randomUUID() + "@test.local", "member_level", level)).longValue();
    }

    private long showtime() {
        return new SimpleJdbcInsert(jdbc).withTableName("showtimes").usingGeneratedKeyColumns("id")
                .usingColumns("movie_id", "room_id", "start_time", "price", "available_seats")
                .executeAndReturnKey(Map.of("movie_id", jdbc.queryForObject("select min(id) from movies", Long.class),
                        "room_id", jdbc.queryForObject("select min(id) from rooms", Long.class),
                        "start_time", java.sql.Timestamp.valueOf("2026-12-05 12:00:00"),
                        "price", 80000L, "available_seats", 20)).longValue();
    }

    @AfterEach
    void cleanup() {
        jdbc.update("delete from bookings where showtime_id in (?, ?)", showtime, otherShowtime);
        jdbc.update("delete from showtimes where id in (?, ?)", showtime, otherShowtime);
        jdbc.update("delete from customers where id in (?, ?)", standard, gold);
    }

    protected void configure(long id, int seats, long price) {
        jdbc.update("update showtimes set available_seats=?, price=? where id=?", seats, price, id);
    }

    protected MvcResult book(long customerId, long showtimeId, int quantity) throws Exception {
        return body(Map.of("customerId", customerId, "showtimeId", showtimeId, "quantity", quantity));
    }

    protected MvcResult body(Map<String, Object> request) throws Exception {
        return mvc.perform(post("/api/bookings").contentType("application/json")
                .content(mapper.writeValueAsString(request))).andReturn();
    }

    protected MvcResult cancel(long id) throws Exception {
        return mvc.perform(post("/api/bookings/{id}/cancel", id)).andReturn();
    }

    protected JsonNode json(MvcResult result) throws Exception {
        return mapper.readTree(result.getResponse().getContentAsByteArray());
    }

    protected void error(MvcResult result, int status, String code) throws Exception {
        assertThat(result.getResponse().getStatus()).isEqualTo(status);
        JsonNode body = json(result);
        assertThat(body.get("status").asInt()).isEqualTo(status);
        assertThat(body.get("error").asText()).isEqualTo(code);
        assertThat(body.get("path").asText()).isEqualTo(result.getRequest().getRequestURI());
        assertThat(body.get("message").asText()).isNotBlank();
        assertThat(body.get("timestamp").asText()).isNotBlank();
        assertThat(body.get("details").isArray()).isTrue();
    }

    protected int seats(long id) {
        return jdbc.queryForObject("select available_seats from showtimes where id=?", Integer.class, id);
    }

    protected int bookingCount(long id) {
        return jdbc.queryForObject("select count(*) from bookings where showtime_id=?", Integer.class, id);
    }

    protected void invariant(long id, int initialSeats) {
        int remaining = seats(id);
        int sold = jdbc.queryForObject("select coalesce(sum(quantity),0) from bookings "
                + "where showtime_id=? and status='CONFIRMED'", Integer.class, id);
        assertThat(remaining).isGreaterThanOrEqualTo(0);
        assertThat(remaining + sold).isEqualTo(initialSeats);
        assertThat(jdbc.queryForObject("select count(*) from bookings where showtime_id=? "
                + "and status='CONFIRMED' and (payment_ref is null or trim(payment_ref)='')", Integer.class, id))
                .isZero();
    }
}
