package vn.rikkei.cinemabox;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MvcResult;
import static org.assertj.core.api.Assertions.assertThat;

@Timeout(30)
class BookingConcurrencyTest extends BookingTestSupport {
    @Autowired DataSource dataSource;

    private List<MvcResult> concurrently(List<Callable<MvcResult>> tasks) throws Exception {
        var executor = Executors.newFixedThreadPool(tasks.size());
        var ready = new CountDownLatch(tasks.size());
        var start = new CountDownLatch(1);
        try {
            var futures = tasks.stream().map(task -> executor.submit(() -> {
                ready.countDown();
                if (!start.await(5, TimeUnit.SECONDS)) throw new IllegalStateException("Start timeout");
                return task.call();
            })).toList();
            assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            var results = new ArrayList<MvcResult>();
            for (var future : futures) results.add(future.get(15, TimeUnit.SECONDS));
            return results;
        } finally {
            start.countDown();
            executor.shutdownNow();
            assertThat(executor.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
    }

    private List<Callable<MvcResult>> requests(int count, long id, int quantity) {
        var tasks = new ArrayList<Callable<MvcResult>>();
        for (int i = 0; i < count; i++) tasks.add(() -> book(standard, id, quantity));
        return tasks;
    }

    private void outcomes(List<MvcResult> results, int successes, int conflicts) throws Exception {
        assertThat(results.stream().filter(r -> r.getResponse().getStatus() == 201).count()).isEqualTo(successes);
        assertThat(results.stream().filter(r -> r.getResponse().getStatus() == 409).count()).isEqualTo(conflicts);
        assertThat(results).hasSize(successes + conflicts);
        for (var result : results) {
            if (result.getResponse().getStatus() != 201) error(result, 409, "NOT_ENOUGH_SEATS");
        }
    }

    @Test
    void oversubscribedShowtimeSellsExactlyRemainingSeats() throws Exception {
        configure(showtime, 5, 80000);
        outcomes(concurrently(requests(10, showtime, 1)), 5, 5);
        assertThat(seats(showtime)).isZero();
        assertThat(bookingCount(showtime)).isEqualTo(5);
        invariant(showtime, 5);
    }

    @Test
    void enoughSeatsNeverRejectValidConcurrentRequests() throws Exception {
        configure(showtime, 20, 80000);
        outcomes(concurrently(requests(8, showtime, 2)), 8, 0);
        assertThat(seats(showtime)).isEqualTo(4);
        invariant(showtime, 20);
    }

    @Test
    void twoShowtimesMaintainIndependentSeatCounts() throws Exception {
        configure(showtime, 3, 80000);
        configure(otherShowtime, 4, 80000);
        var tasks = requests(6, showtime, 1);
        tasks.addAll(requests(6, otherShowtime, 1));
        outcomes(concurrently(tasks), 7, 5);
        assertThat(bookingCount(showtime)).isEqualTo(3);
        assertThat(bookingCount(otherShowtime)).isEqualTo(4);
        invariant(showtime, 3);
        invariant(otherShowtime, 4);
    }

    @Test
    void concurrentCancellationReturnsSeatsOnlyOnce() throws Exception {
        long id = json(book(standard, showtime, 3)).get("id").asLong();
        var tasks = new ArrayList<Callable<MvcResult>>();
        for (int i = 0; i < 6; i++) tasks.add(() -> cancel(id));
        var results = concurrently(tasks);
        assertThat(results.stream().filter(r -> r.getResponse().getStatus() == 200).count()).isEqualTo(1);
        for (var result : results) {
            if (result.getResponse().getStatus() != 200) error(result, 409, "INVALID_STATE");
        }
        assertThat(seats(showtime)).isEqualTo(20);
        assertThat(jdbc.queryForObject("select status from bookings where id=?", String.class, id)).isEqualTo("CANCELLED");
        invariant(showtime, 20);
    }

    @Test
    void bookingAndCancellationConcurrentlyDoNotLoseUpdates() throws Exception {
        configure(showtime, 10, 80000);
        long id = json(book(standard, showtime, 3)).get("id").asLong();
        var tasks = requests(6, showtime, 1);
        tasks.add(() -> cancel(id));
        var results = concurrently(tasks);
        assertThat(results.stream().filter(r -> r.getResponse().getStatus() == 201).count()).isEqualTo(6);
        assertThat(results.stream().filter(r -> r.getResponse().getStatus() == 200).count()).isEqualTo(1);
        assertThat(seats(showtime)).isEqualTo(4);
        invariant(showtime, 10);
    }

    @Test
    void mixedPaymentsHaveCorrectStatusAndNeverLoseSeats() throws Exception {
        // Luôn đủ >=5 ghế để mọi request quantity=5 thực sự đi tới gateway rồi bị từ chối.
        configure(showtime, 12, 250000);
        configure(otherShowtime, 0, 80000);
        var tasks = requests(6, showtime, 1);
        tasks.addAll(requests(4, showtime, 5));
        tasks.addAll(requests(2, otherShowtime, 1));
        var results = concurrently(tasks);
        assertThat(results.stream().filter(r -> r.getResponse().getStatus() == 201).count()).isEqualTo(6);
        assertThat(results.stream().filter(r -> r.getResponse().getStatus() == 402).count()).isEqualTo(4);
        assertThat(results.stream().filter(r -> r.getResponse().getStatus() == 409).count()).isEqualTo(2);
        for (var result : results) {
            int status = result.getResponse().getStatus();
            if (status == 402) error(result, 402, "PAYMENT_FAILED");
            else if (status == 409) error(result, 409, "NOT_ENOUGH_SEATS");
            else assertThat(status).isEqualTo(201);
        }
        assertThat(bookingCount(showtime)).isEqualTo(6);
        assertThat(bookingCount(otherShowtime)).isZero();
        invariant(showtime, 12);
        invariant(otherShowtime, 0);
    }

    @Test
    void lockedShowtimeDoesNotBlockAnotherShowtime() throws Exception {
        try (var connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try (var statement = connection.prepareStatement("select * from showtimes where id=? for update")) {
                statement.setLong(1, showtime);
                try (var rows = statement.executeQuery()) { assertThat(rows.next()).isTrue(); }
            }
            var executor = Executors.newSingleThreadExecutor();
            try {
                var future = executor.submit(() -> book(standard, otherShowtime, 1));
                assertThat(future.get(3, TimeUnit.SECONDS).getResponse().getStatus()).isEqualTo(201);
            } finally {
                connection.rollback();
                executor.shutdownNow();
                assertThat(executor.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
            }
        }
        invariant(showtime, 20);
        invariant(otherShowtime, 20);
    }

    @Test
    void actualLockTimeoutIsNotMisreportedAsInsufficientSeats() throws Exception {
        try (var connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try (var statement = connection.prepareStatement("select * from showtimes where id=? for update")) {
                statement.setLong(1, showtime);
                try (var rows = statement.executeQuery()) { assertThat(rows.next()).isTrue(); }
            }
            try {
                error(book(standard, showtime, 1), 503, "LOCK_TIMEOUT");
            } finally {
                connection.rollback();
            }
        }
        assertThat(bookingCount(showtime)).isZero();
        invariant(showtime, 20);
        assertThat(book(standard, showtime, 1).getResponse().getStatus()).isEqualTo(201);
        invariant(showtime, 20);
    }
}
