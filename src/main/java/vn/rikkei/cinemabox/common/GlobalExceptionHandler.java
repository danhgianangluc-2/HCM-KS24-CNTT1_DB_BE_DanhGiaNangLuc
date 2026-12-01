package vn.rikkei.cinemabox.common;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.dao.PessimisticLockingFailureException;
import vn.rikkei.cinemabox.booking.NotEnoughSeatsException;
import vn.rikkei.cinemabox.booking.InvalidBookingStateException;
import vn.rikkei.cinemabox.payment.PaymentFailedException;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;

import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(NotEnoughSeatsException.class)
    public ResponseEntity<ApiError> handleSeats(NotEnoughSeatsException ex, HttpServletRequest req) {
        return build(HttpStatus.CONFLICT, "NOT_ENOUGH_SEATS", ex.getMessage(), req, List.of());
    }

    @ExceptionHandler(InvalidBookingStateException.class)
    public ResponseEntity<ApiError> handleBookingState(InvalidBookingStateException ex, HttpServletRequest req) {
        return build(HttpStatus.CONFLICT, "INVALID_STATE", ex.getMessage(), req, List.of());
    }

    @ExceptionHandler(PaymentFailedException.class)
    public ResponseEntity<ApiError> handlePayment(PaymentFailedException ex, HttpServletRequest req) {
        return build(HttpStatus.PAYMENT_REQUIRED, "PAYMENT_FAILED", ex.getMessage(), req, List.of());
    }

    @ExceptionHandler(PessimisticLockingFailureException.class)
    public ResponseEntity<ApiError> handleLock(PessimisticLockingFailureException ex, HttpServletRequest req) {
        log.warn("Không lấy được khóa tại {}", req.getRequestURI(), ex);
        return build(HttpStatus.SERVICE_UNAVAILABLE, "LOCK_TIMEOUT",
                "Suất chiếu đang bận, vui lòng thử lại sau", req, List.of());
    }

    private static final Logger log =
            LoggerFactory.getLogger(GlobalExceptionHandler.class);

    // 404 - Không tìm thấy bản ghi
    @ExceptionHandler(ResourceNotFoundException.class)
    public ResponseEntity<ApiError> handleNotFound(
            ResourceNotFoundException ex,
            HttpServletRequest req
    ) {
        return build(
                HttpStatus.NOT_FOUND,
                "NOT_FOUND",
                ex.getMessage(),
                req,
                List.of()
        );
    }

    // 404 - Không tìm thấy endpoint
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiError> handleNoEndpoint(
            NoResourceFoundException ex,
            HttpServletRequest req
    ) {
        return build(
                HttpStatus.NOT_FOUND,
                "NOT_FOUND",
                "Không có endpoint " + req.getRequestURI(),
                req,
                List.of()
        );
    }

    // 405 - Sai HTTP Method
    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiError> handleMethod(
            HttpRequestMethodNotSupportedException ex,
            HttpServletRequest req
    ) {
        return build(
                HttpStatus.METHOD_NOT_ALLOWED,
                "METHOD_NOT_ALLOWED",
                ex.getMessage(),
                req,
                List.of()
        );
    }

    // 400 - Lỗi Bean Validation
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> handleValidation(
            MethodArgumentNotValidException ex,
            HttpServletRequest req
    ) {

        List<ApiError.FieldViolation> details =
                ex.getBindingResult()
                        .getFieldErrors()
                        .stream()
                        .map(error ->
                                new ApiError.FieldViolation(
                                        error.getField(),
                                        error.getDefaultMessage()
                                )
                        )
                        .toList();

        return build(
                HttpStatus.BAD_REQUEST,
                "VALIDATION_FAILED",
                "Dữ liệu không hợp lệ",
                req,
                details
        );
    }

    // 409 - Trùng dữ liệu
    @ExceptionHandler(DuplicateException.class)
    public ResponseEntity<ApiError> handleDuplicate(
            DuplicateException ex,
            HttpServletRequest req
    ) {
        return build(
                HttpStatus.CONFLICT,
                "CONFLICT",
                ex.getMessage(),
                req,
                List.of()
        );
    }

    // 400 - Tham số không hợp lệ
    @ExceptionHandler(BadRequestException.class)
    public ResponseEntity<ApiError> handleBadRequest(
            BadRequestException ex,
            HttpServletRequest req
    ) {
        return build(
                HttpStatus.BAD_REQUEST,
                "BAD_REQUEST",
                ex.getMessage(),
                req,
                List.of()
        );
    }

    // 400 - JSON không hợp lệ hoặc sai kiểu dữ liệu
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> handleUnreadableBody(
            HttpMessageNotReadableException ex,
            HttpServletRequest req
    ) {
        return build(
                HttpStatus.BAD_REQUEST,
                "BAD_REQUEST",
                "Request body không hợp lệ",
                req,
                List.of()
        );
    }

    // 400 - Sai kiểu tham số
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiError> handleTypeMismatch(
            MethodArgumentTypeMismatchException ex,
            HttpServletRequest req
    ) {
        return build(
                HttpStatus.BAD_REQUEST,
                "BAD_REQUEST",
                "Tham số không hợp lệ: " + ex.getName(),
                req,
                List.of()
        );
    }

    // 400 - Thiếu tham số bắt buộc
    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiError> handleMissingParameter(
            MissingServletRequestParameterException ex,
            HttpServletRequest req
    ) {
        return build(
                HttpStatus.BAD_REQUEST,
                "BAD_REQUEST",
                "Thiếu tham số: " + ex.getParameterName(),
                req,
                List.of()
        );
    }

    // 400 - Body gửi không đúng định dạng yêu cầu
    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiError> handleMediaType(
            HttpMediaTypeNotSupportedException ex,
            HttpServletRequest req
    ) {
        return build(
                HttpStatus.BAD_REQUEST,
                "BAD_REQUEST",
                "Định dạng request body không hợp lệ",
                req,
                List.of()
        );
    }

    // 500 - Lỗi chưa được xử lý
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> handleOther(
            Exception ex,
            HttpServletRequest req
    ) {

        log.error(
                "Lỗi chưa xử lý tại {}",
                req.getRequestURI(),
                ex
        );

        return build(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "INTERNAL_ERROR",
                "Lỗi hệ thống",
                req,
                List.of()
        );
    }

    // Tạo response lỗi chung
    protected ResponseEntity<ApiError> build(
            HttpStatus status,
            String error,
            String message,
            HttpServletRequest req,
            List<ApiError.FieldViolation> details
    ) {

        ApiError body = ApiError.of(
                status.value(),
                error,
                message,
                req.getRequestURI(),
                details
        );

        return ResponseEntity.status(status).body(body);
    }
}
