package vn.rikkei.cinemabox.booking;

public class InvalidBookingStateException extends RuntimeException {
    public InvalidBookingStateException() {
        super("Chỉ có thể hủy booking đang CONFIRMED");
    }
}
