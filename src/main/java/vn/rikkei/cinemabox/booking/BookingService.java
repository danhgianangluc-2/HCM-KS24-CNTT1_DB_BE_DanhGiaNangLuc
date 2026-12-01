package vn.rikkei.cinemabox.booking;

import java.math.BigDecimal;
import java.math.RoundingMode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.rikkei.cinemabox.common.ResourceNotFoundException;
import vn.rikkei.cinemabox.customer.Customer;
import vn.rikkei.cinemabox.customer.CustomerRepository;
import vn.rikkei.cinemabox.payment.PaymentGateway;
import vn.rikkei.cinemabox.showtime.Showtime;
import vn.rikkei.cinemabox.showtime.ShowtimeRepository;

@Service
public class BookingService {
    private final BookingRepository bookings;
    private final CustomerRepository customers;
    private final ShowtimeRepository showtimes;
    private final PaymentGateway paymentGateway;

    public BookingService(BookingRepository bookings, CustomerRepository customers,
            ShowtimeRepository showtimes, PaymentGateway paymentGateway) {
        this.bookings = bookings;
        this.customers = customers;
        this.showtimes = showtimes;
        this.paymentGateway = paymentGateway;
    }

    @Transactional
    public BookingResponse create(CreateBookingRequest request) {
        Customer customer = customers.findById(request.customerId()).orElseThrow(() ->
                new ResourceNotFoundException("Không tìm thấy khách hàng id=" + request.customerId()));
        // Đọc và kiểm tra ghế sau khi đã khóa dòng; giữ khóa đến commit/rollback.
        Showtime showtime = lockShowtime(request.showtimeId());
        if (showtime.getAvailableSeats() < request.quantity()) {
            throw new NotEnoughSeatsException();
        }
        BigDecimal amount = BigDecimal.valueOf(showtime.getPrice())
                .multiply(BigDecimal.valueOf(request.quantity()));
        if ("GOLD".equals(customer.getMemberLevel())) {
            amount = amount.multiply(new BigDecimal("0.95"));
        }
        long totalAmount = amount.setScale(0, RoundingMode.FLOOR).longValueExact();
        showtime.setAvailableSeats(showtime.getAvailableSeats() - request.quantity());
        // Runtime exception từ gateway đi qua transaction proxy để rollback toàn bộ DB.
        String paymentRef = paymentGateway.charge(customer.getId(), totalAmount);
        Booking booking = new Booking();
        booking.setCustomer(customer);
        booking.setShowtime(showtime);
        booking.setQuantity(request.quantity());
        booking.setTotalAmount(totalAmount);
        booking.setStatus("CONFIRMED");
        booking.setPaymentRef(paymentRef);
        return BookingResponse.from(bookings.save(booking));
    }

    @Transactional
    public BookingResponse cancel(Long id) {
        // Chỉ đọc scalar ID trước: không đưa booking cũ vào persistence context.
        Long showtimeId = bookings.findShowtimeIdById(id).orElseThrow(() ->
                new ResourceNotFoundException("Không tìm thấy booking id=" + id));
        // Cùng thứ tự khóa với create: showtime trước, booking sau, tránh vòng chờ.
        Showtime showtime = lockShowtime(showtimeId);
        Booking booking = bookings.findByIdForUpdate(id).orElseThrow(() ->
                new ResourceNotFoundException("Không tìm thấy booking id=" + id));
        if (!"CONFIRMED".equals(booking.getStatus())) {
            throw new InvalidBookingStateException();
        }
        booking.setStatus("CANCELLED");
        showtime.setAvailableSeats(Math.addExact(showtime.getAvailableSeats(), booking.getQuantity()));
        return BookingResponse.from(booking);
    }

    private Showtime lockShowtime(Long id) {
        return showtimes.findByIdForUpdate(id).orElseThrow(() ->
                new ResourceNotFoundException("Không tìm thấy suất chiếu id=" + id));
    }
}
