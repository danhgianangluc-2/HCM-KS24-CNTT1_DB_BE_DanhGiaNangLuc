package vn.rikkei.cinemabox;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.SpyBean;
import vn.rikkei.cinemabox.payment.FakePaymentGateway;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;

class BookingRollbackTest extends BookingTestSupport {
    @SpyBean FakePaymentGateway gateway;
    @Autowired EntityManager entityManager;

    @Test
    void evenFlushedSeatUpdateRollsBackWhenRealGatewayRejectsPayment() throws Exception {
        configure(showtime, 5, 250000);
        doAnswer(invocation -> {
            // Ép SQL UPDATE chạy trước lỗi để kiểm chứng rollback thật, không chỉ dirty checking.
            entityManager.flush();
            assertThat(((Number) entityManager.createNativeQuery(
                    "select available_seats from showtimes where id=:id")
                    .setParameter("id", showtime).getSingleResult()).intValue()).isZero();
            return invocation.callRealMethod();
        }).when(gateway).charge(standard, 1250000L);
        error(book(standard, showtime, 5), 402, "PAYMENT_FAILED");
        assertThat(seats(showtime)).isEqualTo(5);
        assertThat(bookingCount(showtime)).isZero();
        invariant(showtime, 5);
    }
}
