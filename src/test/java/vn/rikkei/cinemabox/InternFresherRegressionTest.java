package vn.rikkei.cinemabox;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class InternFresherRegressionTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper mapper;

    @Test
    void showtimesMatchDatabaseAndAreSorted() throws Exception {
        long movieId = jdbc.queryForObject("select min(movie_id) from showtimes", Long.class);
        var result = mvc.perform(get("/api/movies/{id}/showtimes", movieId))
                .andExpect(status().isOk()).andReturn();
        var body = mapper.readTree(result.getResponse().getContentAsByteArray());
        var expected = jdbc.queryForList("select s.id, r.name, s.available_seats from showtimes s "
                + "join rooms r on r.id=s.room_id where s.movie_id=? order by s.start_time", movieId);
        assertThat(body.size()).isEqualTo(expected.size());
        for (int i = 0; i < expected.size(); i++) {
            assertThat(body.get(i).get("id").asLong()).isEqualTo(((Number) expected.get(i).get("id")).longValue());
            assertThat(body.get(i).get("roomName").asText()).isEqualTo(expected.get(i).get("name"));
            assertThat(body.get(i).get("availableSeats").asInt()).isEqualTo(expected.get(i).get("available_seats"));
        }
        mvc.perform(get("/api/movies/{id}/showtimes", Long.MAX_VALUE))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.error").value("NOT_FOUND"));
    }

    @Test
    void customerCreateReadDuplicateAndValidationRemainCorrect() throws Exception {
        String email = java.util.UUID.randomUUID() + "@test.local";
        String request = "{\"fullName\":\"Regression\",\"email\":\"" + email + "\"}";
        try {
            var created = mvc.perform(post("/api/customers").contentType("application/json").content(request))
                    .andExpect(status().isCreated()).andExpect(jsonPath("$.memberLevel").value("STANDARD")).andReturn();
            long id = mapper.readTree(created.getResponse().getContentAsByteArray()).get("id").asLong();
            mvc.perform(get("/api/customers/{id}", id)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.email").value(email));
            mvc.perform(post("/api/customers").contentType("application/json").content(request))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.error").value("CONFLICT"));
            mvc.perform(post("/api/customers").contentType("application/json").content("{}"))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("VALIDATION_FAILED"));
            mvc.perform(get("/api/customers/{id}", Long.MAX_VALUE)).andExpect(status().isNotFound());
        } finally {
            jdbc.update("delete from customers where email=?", email);
        }
    }

    @Test
    void customerPaginationFilterAndInvalidParametersRemainCorrect() throws Exception {
        var result = mvc.perform(get("/api/customers").param("memberLevel", "GOLD").param("size", "2"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.page").value(0))
                .andExpect(jsonPath("$.size").value(2)).andReturn();
        var response = mapper.readTree(result.getResponse().getContentAsByteArray());
        assertThat(response.get("totalElements").asLong()).isEqualTo(jdbc.queryForObject(
                "select count(*) from customers where member_level='GOLD'", Long.class));
        var expected = jdbc.queryForList("select id from customers where member_level='GOLD' order by id limit 2", Long.class);
        for (int i = 0; i < expected.size(); i++) {
            assertThat(response.get("content").get(i).get("id").asLong()).isEqualTo(expected.get(i));
        }
        for (String[] parameter : new String[][]{{"page", "-1"}, {"size", "0"}, {"size", "26"}, {"memberLevel", "VIP"}}) {
            mvc.perform(get("/api/customers").param(parameter[0], parameter[1]))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("BAD_REQUEST"));
        }
    }

    @Test
    void existingSqlQueriesRetainSeedResults() throws Exception {
        // Hằng số chỉ là expected của seed trong test, không có trong nghiệp vụ.
        assertThat(jdbc.queryForList(Files.readString(Path.of("sql/intern/i1_phim_tuoi_lon.sql")))).hasSize(3);
        assertThat(jdbc.queryForList(Files.readString(Path.of("sql/intern/i2_suat_phim_hanh_dong.sql")))).hasSize(7);
        assertThat(jdbc.queryForList(Files.readString(Path.of("sql/intern/i3_ve_ngay_05_12.sql")))).hasSize(8);
        var revenue = jdbc.queryForList(Files.readString(Path.of("sql/fresher/f2_doanh_thu_theo_ngay.sql")));
        assertThat(revenue).hasSize(3);
        assertThat(revenue.stream().map(r -> ((Number) r.get("doanh_thu")).longValue()).toList())
                .containsExactly(1331000L, 1709500L, 170000L);
        var rooms = jdbc.queryForList(Files.readString(Path.of("sql/fresher/f3_phong_nhieu_suat.sql")));
        assertThat(rooms).hasSize(4);
        assertThat(rooms.stream().map(r -> ((Number) r.get("so_suat")).longValue()).toList())
                .containsExactly(4L, 4L, 3L, 3L);
    }

    @Test
    void refundsDdlStillEnforcesConstraints() throws Exception {
        // Database độc lập: DDL H2 tự commit, không tác động schema của các test API.
        try (var connection = java.sql.DriverManager.getConnection("jdbc:h2:mem:refund_regression;MODE=MySQL", "sa", "");
             var statement = connection.createStatement()) {
            statement.execute("create table bookings (id bigint primary key)");
            statement.execute("insert into bookings values (1), (2), (3)");
            statement.execute(Files.readString(Path.of("sql/fresher/f1_refunds.sql")));
            statement.execute("insert into refunds (booking_id, amount, reason) values (1, 100, 'test')");
            try (var rows = statement.executeQuery("select status, created_at from refunds")) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getString(1)).isEqualTo("PENDING");
                assertThat(rows.getTimestamp(2)).isNotNull();
            }
            for (String values : new String[]{"(1, 100, 'duplicate', 'PENDING')", "(2, 0, 'zero', 'PENDING')",
                    "(2, 100, 'invalid', 'UNKNOWN')", "(99, 100, 'missing', 'PENDING')"}) {
                assertThatThrownBy(() -> statement.execute(
                        "insert into refunds (booking_id, amount, reason, status) values " + values))
                        .isInstanceOf(java.sql.SQLException.class);
            }
        }
    }
}
