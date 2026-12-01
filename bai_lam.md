# Bài làm CinemaBox – Database + Backend

Họ tên:
Mã sinh viên:
Lớp:

## Pha 1 (không dùng AI)

Tự đánh dấu phần đã xong trước mốc 1 (chỉ để GV tham khảo, không thay cho kết quả chấm):

- [X] I1  - [X] I2  - [X] I3  - [X] Endpoint GET /api/movies/{id}/showtimes
- [X] F1  - [X] F2  - [X] F3  - [X] API khách hàng (tạo, xem, danh sách, validate, lỗi)

Ghi chú (nếu có):

## Pha 2 (được dùng AI)

### Cách bạn chống bán vượt số ghế khi nhiều người đặt cùng lúc

Triển khai `PESSIMISTIC_WRITE` trên đúng dòng showtime trong `BookingService.create/cancel`, giữ khóa đến hết `@Transactional` rồi mới trả response từ Controller. Kiểm tra ghế diễn ra sau khi khóa; các suất khác nhau không dùng khóa Java chung. Hủy đọc scalar showtimeId, khóa showtime trước rồi khóa booking và kiểm tra CONFIRMED để không hoàn ghế hai lần. Kiểm chứng bằng MockMvc nhiều luồng, JDBC đọc dữ liệu đã commit và test giữ khóa một suất nhưng vẫn đặt được suất khác.

| Phương án | Đánh giá và lựa chọn của AI trong triển khai |
|---|---|
| Pessimistic locking | Chọn: phù hợp Entity/JPA hiện có, không thêm cột, dễ hiểu, tránh retry thanh toán khi cạnh tranh ghế. Nhược điểm: giữ khóa và connection trong lúc gọi gateway (~80 ms), các request cùng suất phải chờ. |
| Optimistic locking | Cần cột version và cơ chế retry khi xung đột; nếu charge trước khi phát hiện xung đột thì có nguy cơ thanh toán lặp. Không chọn cho phạm vi này. |
| Atomic conditional update | Có thể dùng UPDATE ... SET available_seats=available_seats-:q WHERE id=:id AND available_seats>=:q rồi kiểm tra số dòng; vẫn cần transaction rollback, đồng bộ persistence context và xử lý hủy. Hợp lệ nhưng không chọn vì khóa JPA phù hợp cấu trúc bài tập hơn. |

Luồng đặt: `BookingController.create` validate DTO → `BookingService.create` mở transaction → CustomerRepository tìm khách → ShowtimeRepository.findByIdForUpdate khóa/đọc suất → kiểm tra ghế → tính tiền bằng BigDecimal, GOLD nhân 0.95 và FLOOR tới đồng → giảm ghế → PaymentGateway.charge → lưu Booking CONFIRMED/paymentRef → đổi sang BookingResponse trong transaction → commit → HTTP 201.

Luồng hủy: `BookingController.cancel` → `BookingService.cancel` mở transaction → BookingRepository.findShowtimeIdById (scalar, tránh cache Entity cũ) → khóa showtime → BookingRepository.findByIdForUpdate → kiểm tra trạng thái → đổi CANCELLED và cộng quantity → DTO → commit → HTTP 200. Showtime của booking không có API thay đổi. Mọi luồng ghi booking hiện tại tuân theo thứ tự khóa showtime rồi booking, không tạo vòng chờ khóa ngược thứ tự.

Lock timeout lấy từ cấu hình H2 đã có `LOCK_TIMEOUT=10000`. Test thật phát hiện Hikari loại connection khi gặp H2 `50200/HYT00`, làm lỗi rollback che mất lỗi khóa. `H2LockTimeoutExceptionOverride` giữ connection riêng cho mã lỗi này; các lỗi khác tiếp tục cơ chế mặc định. Handler trả 503 `LOCK_TIMEOUT`, không suy diễn thành 409 `NOT_ENOUGH_SEATS`; không tự retry thao tác charge. CHECK `ck_showtimes_available_seats` là lớp bảo vệ ở DB kể cả khi chạy SQL trực tiếp.

### Cách bạn hoàn tác khi thanh toán lỗi

`PaymentFailedException` có sẵn kế thừa RuntimeException và đi ra khỏi public method `@Transactional`, nên Spring rollback transaction trước khi GlobalExceptionHandler trả 402 `PAYMENT_FAILED`. Ghế giảm trong transaction bị hoàn tác; booking chỉ được lưu sau khi charge thành công. Test thường kiểm tra DB sau HTTP response; test `BookingRollbackTest` còn ép flush UPDATE trước khi gọi gateway thật để chứng minh cả SQL đã chạy cũng bị rollback. Không có transaction bao ngoài các test booking, không sửa FakePaymentGateway, không bổ sung hoàn tiền.

Rollback DB không thể hoàn tác tác động bên ngoài nếu gateway đã charge thành công nhưng commit DB thất bại. Đây là giới hạn của bài tập; hệ thống thật cần idempotency/reconciliation hoặc cơ chế bù giao dịch riêng, ngoài phạm vi hiện tại.

### Test bạn đã viết (tên lớp, tên test, mỗi test kiểm tra điều gì)

Các lớp nằm trong `src/test/java/vn/rikkei/cinemabox`. `BookingTestSupport` sinh ID từ DB, tạo fixture riêng từng test, dọn đúng fixture, cung cấp kiểm tra ApiError và invariant. Không hardcode ID trong mã nghiệp vụ.

| Lớp | Phương thức | Nội dung kiểm chứng |
|---|---|---|
| BookingApiTest | standardBookingPersistsAndReturnsExactContract | 201, đúng 8 trường response, tiền STANDARD, dữ liệu DB, paymentRef, ghế |
| BookingApiTest | goldDiscountFloorsFractionalDong | 80001 × 3 × 0.95 = 228002.85, lưu/trả 228002 |
| BookingApiTest | exactRemainingSeatsSucceedThenExcessDoesNotChangeData | Đặt hết chính xác số ghế; request tiếp theo 409 và dữ liệu không đổi |
| BookingApiTest | insufficientSeatsDoNotChangeData | Còn 2, đặt 3: 409 NOT_ENOUGH_SEATS, không booking mới |
| BookingApiTest | invalidQuantityIsFieldValidationError | 3 lượt: quantity 0, -1, 6; 400 VALIDATION_FAILED và details.quantity |
| BookingApiTest | missingRequiredFieldIsNamed | 3 lượt: thiếu từng trường bắt buộc, details đúng tên trường, DB không đổi |
| BookingApiTest | nullFieldsAreAllReported | Ba trường null đều được liệt kê trong details |
| BookingApiTest | absentCustomerAndShowtimeReturn404 | Khách hoặc suất không tồn tại, 404 NOT_FOUND, DB không đổi |
| BookingApiTest | rejectedPaymentRollsBackAndFollowingBookingWorks | 1.250.000 bị từ chối, ghế nguyên/không booking; 1.000.000 sau đó được đặt |
| BookingApiTest | cancelReturnsSeatsOnceAndPreservesPaymentInformation | Hủy 200, đúng body và trạng thái DB, giữ paymentRef; hủy lại 409 INVALID_STATE |
| BookingApiTest | cancelMissingBookingReturns404 | Hủy ID không có: 404 NOT_FOUND |
| BookingApiTest | databaseRejectsNegativeSeats | SQL UPDATE ghế -1 bị DataIntegrityViolationException; ghế không đổi |
| BookingApiTest | malformedJsonAndWrongPathTypeUseApiError | JSON hỏng, ID path sai kiểu đều có ApiError 400 |
| BookingConcurrencyTest | oversubscribedShowtimeSellsExactlyRemainingSeats | 10 request/5 ghế: đúng 5 thành công và 5 hết ghế, không oversell |
| BookingConcurrencyTest | enoughSeatsNeverRejectValidConcurrentRequests | 8 request × 2 vé/20 ghế: tất cả 201, còn 4 |
| BookingConcurrencyTest | twoShowtimesMaintainIndependentSeatCounts | Hai suất 3 và 4 ghế, 6 request mỗi suất: bán đúng 3 và 4, không mất ghế |
| BookingConcurrencyTest | concurrentCancellationReturnsSeatsOnlyOnce | 6 request hủy một booking: đúng 1 HTTP 200, 5 INVALID_STATE, hoàn một lần |
| BookingConcurrencyTest | bookingAndCancellationConcurrentlyDoNotLoseUpdates | 6 đặt và 1 hủy đồng thời: mọi request hợp lệ thành công, ghế khớp |
| BookingConcurrencyTest | mixedPaymentsHaveCorrectStatusAndNeverLoseSeats | Cùng suất 12 ghế: 6 đặt một vé thành công, 4 đặt 5 vé bị gateway từ chối; suất khác hết ghế trả 2 lỗi 409; đúng 201/402/409 và invariant |
| BookingConcurrencyTest | lockedShowtimeDoesNotBlockAnotherShowtime | Giữ khóa JDBC suất A, đặt B vẫn hoàn tất trước khi nhả A |
| BookingConcurrencyTest | actualLockTimeoutIsNotMisreportedAsInsufficientSeats | Giữ khóa >10 giây: 503 LOCK_TIMEOUT, DB không đổi; nhả khóa rồi đặt được |
| BookingRollbackTest | evenFlushedSeatUpdateRollsBackWhenRealGatewayRejectsPayment | Spy chỉ ép flush để quan sát SQL; gọi gateway thật; sau 402 ghế phục hồi và không có booking |
| InternFresherRegressionTest | showtimesMatchDatabaseAndAreSorted | API Intern trả dữ liệu/roomName/sắp xếp khớp JDBC, ID vắng trả 404 |
| InternFresherRegressionTest | customerCreateReadDuplicateAndValidationRemainCorrect | Tạo/read khách, mặc định STANDARD, trùng email 409, validation 400, vắng 404 |
| InternFresherRegressionTest | customerPaginationFilterAndInvalidParametersRemainCorrect | Lọc GOLD, phân trang, sort ID, count và tham số sai |
| InternFresherRegressionTest | existingSqlQueriesRetainSeedResults | Chạy I1/I2/I3/F2/F3, đối chiếu count, doanh thu seed và số suất theo phòng |
| InternFresherRegressionTest | refundsDdlStillEnforcesConstraints | Chạy F1 trên H2 riêng, kiểm tra default, timestamp, UNIQUE/FK/CHECK |

Concurrency dùng ExecutorService, ready/start CountDownLatch để xuất phát cùng lúc, future timeout 15 giây, test timeout 30 giây và shutdownNow/awaitTermination trong finally. Cổng thanh toán thật được dùng trong các test API/concurrency. Test mixed đảm bảo luôn còn ít nhất 6 ghế ở suất giá 250000 nên cả 4 request quantity=5 thực sự tới gateway (không bị chặn sớm do thiếu ghế). Mọi test concurrency kiểm tra ghế không âm, tổng quantity CONFIRMED khớp phần ghế bị trừ và paymentRef không rỗng. Invariant sau hủy tính tổng CONFIRMED còn hiệu lực, không cộng booking CANCELLED.

### Kết quả chạy thực tế và audit

- Audit trước sửa: working tree sạch; đọc build/config/schema/data, toàn bộ Entity/Repository/DTO/controller/service/payment/common và TuKiemTraTest; booking mới chỉ có Entity + Repository. Không tìm thấy AGENTS.md áp dụng.
- Baseline `.\gradlew.bat test bootJar`: BUILD SUCCESSFUL, 2 test gốc qua. Sandbox ban đầu chặn fileHashes.lock; đã chạy lại bằng quyền được cấp.
- Lần test đầu: 27/28 qua; phát hiện lỗi Hikari đóng connection khi timeout H2. Sửa exception override và cấu hình; một lượt compile phát hiện tên enum Override che annotation, đã dùng `@java.lang.Override`.
- Sau sửa timeout và thêm hồi quy: 31/33 qua; hai lỗi thuộc test hồi quy mới (đọc response bằng encoding mặc định MockMvc; cộng thiếu booking seed 540000). Đổi đọc JSON từ byte UTF-8 và đối chiếu lại data.sql, không sửa hành vi Intern/Fresher hay test gốc.
- Kết quả cuối ngày 01/12/2026: `.\gradlew.bat test` BUILD SUCCESSFUL (29 giây), **33/33 test qua, 0 failure/error/skipped**: BookingApiTest 17, BookingConcurrencyTest 8, BookingRollbackTest 1, InternFresherRegressionTest 5, TuKiemTraTest 2. `.\gradlew.bat bootJar` BUILD SUCCESSFUL (2 giây), tạo `build/libs/cinemabox.jar`. XML và HTML nằm trong thư mục build như hướng dẫn bên dưới.
- `git diff --check`: qua, không báo lỗi whitespace. `git status --short`: 12 file mới, 6 file sửa đúng danh sách bên dưới. `git diff --exit-code` trên build.gradle, Wrapper, TuKiemTraTest, toàn bộ payment, data.sql và SQL Intern/Fresher trả 0 (giữ nguyên). Không commit/push.
- Môi trường chạy thực tế: Windows, JDK 23.0.2, Gradle Wrapper 8.14.3, Spring Boot 3.3.5; build giữ source/target Java 17. Chạy trên runtime JDK 17 riêng: NOT VERIFIED.

### Đối chiếu rubric chính thức (người dùng cung cấp trong phiên)

Tên lớp triển khai ở `src/main/java/vn/rikkei/cinemabox`; tên test ở bảng trên. Trạng thái PASS dưới đây dựa trên suite 33/33 xanh và kiểm tra dữ liệu DB thực tế. Tổng: Database 8/8, Backend 8/8, hoàn thành 16/16 tiêu chí Junior và nâng cao trong phạm vi kiểm chứng tự động của repository.

| Mã | Nội dung tiêu chí | File/phương thức triển khai | Test/bằng chứng | Trạng thái |
|---|---|---|---|---|
| DB-J1 | Đặt hợp lệ trừ ghế, CONFIRMED đúng tiền, có payment_ref | booking/BookingService.java:create | standardBookingPersistsAndReturnsExactContract; goldDiscountFloorsFractionalDong | PASS |
| DB-J2 | Đặt vừa đủ được; vượt/sai không đổi dữ liệu | BookingService.create; CreateBookingRequest.java | exactRemainingSeatsSucceedThenExcessDoesNotChangeData; insufficientSeatsDoNotChangeData; invalidQuantityIsFieldValidationError; missingRequiredFieldIsNamed | PASS |
| DB-J3 | Đồng thời một suất bán đủ, không vượt/từ chối nhầm | BookingService.create; showtime/ShowtimeRepository.java:findByIdForUpdate | oversubscribedShowtimeSellsExactlyRemainingSeats; enoughSeatsNeverRejectValidConcurrentRequests | PASS |
| DB-J4 | Hai suất đồng thời, không vượt, ghế khớp vé | BookingService.create; ShowtimeRepository.findByIdForUpdate | twoShowtimesMaintainIndependentSeatCounts; lockedShowtimeDoesNotBlockAnotherShowtime | PASS |
| DB-J5 | Invariant ghế và payment_ref | BookingService.create/cancel | BookingTestSupport.invariant được gọi sau các ca API/concurrency/rollback | PASS |
| DB-JA1 | DB chặn ghế âm | resources/schema.sql:ck_showtimes_available_seats | databaseRejectsNegativeSeats | PASS |
| DB-JA2 | Đồng thời xen thanh toán lỗi, dữ liệu đúng | BookingService.create | mixedPaymentsHaveCorrectStatusAndNeverLoseSeats | PASS |
| DB-JA3 | Hủy chuyển CANCELLED, trả ghế đúng | BookingService.cancel; BookingRepository.java:findByIdForUpdate | cancelReturnsSeatsOnceAndPreservesPaymentInformation; concurrentCancellationReturnsSeatsOnlyOnce; bookingAndCancellationConcurrentlyDoNotLoseUpdates | PASS |
| BE-J1 | 201 đúng body, GOLD giảm 5% | BookingController.java:create; BookingService.create; BookingResponse.java:from | standardBookingPersistsAndReturnsExactContract; goldDiscountFloorsFractionalDong | PASS |
| BE-J2 | quantity sai 400, khách/suất vắng 404 | CreateBookingRequest; BookingService.create; common/GlobalExceptionHandler.java | invalidQuantityIsFieldValidationError; absentCustomerAndShowtimeReturn404; missingRequiredFieldIsNamed | PASS |
| BE-J3 | Không đủ ghế: 409 NOT_ENOUGH_SEATS | BookingService.create; GlobalExceptionHandler.handleSeats | insufficientSeatsDoNotChangeData; exactRemainingSeatsSucceedThenExcessDoesNotChangeData | PASS |
| BE-J4 | Thanh toán lỗi: 402 PAYMENT_FAILED, rollback | BookingService.create; GlobalExceptionHandler.handlePayment | rejectedPaymentRollsBackAndFollowingBookingWorks; evenFlushedSeatUpdateRollsBackWhenRealGatewayRejectsPayment | PASS |
| BE-J5 | Có test khó, payment lỗi; mọi test xanh | Các lớp test mới | Suite cuối 33/33 qua, 0 failure/error/skipped, gồm test payment lỗi và rollback thật | PASS |
| BE-JA1 | API hủy đúng | BookingController.cancel; BookingService.cancel; GlobalExceptionHandler.handleBookingState | cancelReturnsSeatsOnceAndPreservesPaymentInformation; cancelMissingBookingReturns404; concurrentCancellationReturnsSeatsOnlyOnce | PASS |
| BE-JA2 | Test đồng thời tự viết chạy xanh | BookingConcurrencyTest.java | 8/8 test concurrency qua, gồm timeout thật | PASS |
| BE-JA3 | Đồng thời xen payment lỗi: mã HTTP đúng | BookingController.create; GlobalExceptionHandler.handlePayment/handleSeats | mixedPaymentsHaveCorrectStatusAndNeverLoseSeats: 6×201, 4×402, 2×409 | PASS |

Xếp level chính thức còn phụ thuộc điều kiện Fresher cùng kỹ năng đã tự làm đạt ở mốc 1. Người dùng cho biết đã hoàn thành Intern/Fresher; AI không xác nhận thay giảng viên về mốc 1.

### File mới và file chỉnh sửa

Đường dẫn Java dưới `src/main/java/vn/rikkei/cinemabox/`:

| Loại | File | Mục đích |
|---|---|---|
| Mới | booking/CreateBookingRequest.java | Ba trường bắt buộc, quantity 1–5 |
| Mới | booking/BookingResponse.java | Đúng hợp đồng response, không trả Entity |
| Mới | booking/BookingController.java | POST đặt và POST hủy |
| Mới | booking/BookingService.java | Transaction, tính tiền, khóa, charge, đặt/hủy |
| Mới | booking/NotEnoughSeatsException.java | Phân biệt lỗi hết ghế |
| Mới | booking/InvalidBookingStateException.java | Phân biệt trạng thái không thể hủy |
| Mới | common/H2LockTimeoutExceptionOverride.java | Cho phép rollback sau lỗi khóa H2 |
| Sửa | booking/BookingRepository.java | Query scalar showtimeId và khóa booking |
| Sửa | showtime/ShowtimeRepository.java | Khóa ghi theo ID suất |
| Sửa | common/GlobalExceptionHandler.java | ApiError cho 402, hai loại 409 và 503 khóa |
| Sửa | src/main/resources/schema.sql | CHECK available_seats >= 0 |
| Sửa | src/main/resources/application.properties | Đăng ký Hikari exception override |
| Mới | src/test/java/vn/rikkei/cinemabox/BookingTestSupport.java | Fixture riêng, JDBC assertions, helper HTTP |
| Mới | src/test/java/vn/rikkei/cinemabox/BookingApiTest.java | 17 lượt test API/DB |
| Mới | src/test/java/vn/rikkei/cinemabox/BookingConcurrencyTest.java | 8 test đồng thời/khóa |
| Mới | src/test/java/vn/rikkei/cinemabox/BookingRollbackTest.java | 1 test rollback SQL đã flush |
| Mới | src/test/java/vn/rikkei/cinemabox/InternFresherRegressionTest.java | 5 test hồi quy API/SQL |
| Sửa | bai_lam.md | Giải thích, bằng chứng, rubric, hướng dẫn và nhật ký nháp |

Giữ nguyên dependencies/build.gradle, Gradle Wrapper, TuKiemTraTest.java, PaymentGateway/FakePaymentGateway/PaymentFailedException, data.sql, các Entity và SQL Intern/Fresher. Không commit/push.

### Hướng dẫn tự kiểm thử Postman và H2 Console

Chạy `.\gradlew.bat bootRun` tại thư mục project hoặc `java -jar build/libs/cinemabox.jar` sau bootJar. Base URL `http://localhost:8080`, JSON body dùng header `Content-Type: application/json`. H2 Console: `http://localhost:8080/h2-console`, JDBC URL `jdbc:h2:mem:cinemabox`, user `sa`, password trống; kết nối khi ứng dụng còn chạy. H2 in-memory reset dữ liệu khi khởi động lại.

Các ID dưới đây là fixture của data.sql để thử bằng tay, không phải ID hardcode trong nghiệp vụ. Nên khởi động mới trước nhóm thử để kết quả khớp:

| Thao tác | URL/body | Kết quả dự kiến |
|---|---|---|
| STANDARD | POST /api/bookings, `{"customerId":2,"showtimeId":9,"quantity":2}` | 201; 160000; CONFIRMED; paymentRef PAY-...; ghế 100→98 |
| GOLD | POST /api/bookings, `{"customerId":1,"showtimeId":9,"quantity":2}` | 201; 152000; ghế giảm thêm 2 |
| Thiếu trường | POST /api/bookings, `{"customerId":2,"showtimeId":9}` | 400 VALIDATION_FAILED; details có quantity |
| Quantity sai | POST /api/bookings, body như STANDARD nhưng quantity 0/-1/6 | 400 VALIDATION_FAILED; DB không đổi |
| Khách vắng | POST /api/bookings, `{"customerId":999999,"showtimeId":9,"quantity":1}` | 404 NOT_FOUND |
| Suất vắng | POST /api/bookings, `{"customerId":2,"showtimeId":999999,"quantity":1}` | 404 NOT_FOUND |
| Hết ghế | POST /api/bookings, `{"customerId":2,"showtimeId":10,"quantity":1}` | 409 NOT_ENOUGH_SEATS; ghế vẫn 0 |
| Payment lỗi | POST /api/bookings, `{"customerId":2,"showtimeId":14,"quantity":5}` | 402 PAYMENT_FAILED (1.250.000); ghế vẫn 40 nếu chưa sửa suất này; không booking mới |
| Hủy | POST /api/bookings/{id}/cancel, thay id bằng ID vừa được tạo, không body | 200 CANCELLED, ghế cộng đúng quantity, paymentRef giữ nguyên |
| Hủy lại | POST cùng URL | 409 INVALID_STATE, không cộng ghế nữa |
| Hủy ID vắng | POST /api/bookings/999999/cancel | 404 NOT_FOUND |

SQL kiểm tra trước/sau request:

```sql
SELECT id, price, available_seats FROM showtimes WHERE id IN (9, 10, 14);
SELECT id, customer_id, showtime_id, quantity, total_amount, status, payment_ref
FROM bookings ORDER BY id DESC;

-- DB phải từ chối câu này vì CHECK; giá trị cũ không thay đổi.
UPDATE showtimes SET available_seats = -1 WHERE id = 9;
```

Thử làm tròn và đặt vừa đủ bằng fixture riêng, không sửa booking mẫu:

```sql
INSERT INTO showtimes(movie_id, room_id, start_time, price, available_seats)
VALUES (1, 1, TIMESTAMP '2026-12-07 10:00:00', 80001, 3);
SELECT MAX(id) AS test_showtime_id FROM showtimes;
```

Lấy `test_showtime_id` vừa tạo để POST `{"customerId":1,"showtimeId":<ID vừa lấy>,"quantity":3}`: 201, totalAmount 228002, ghế 0. Đặt thêm 1 vé: 409. Hủy booking vừa tạo: 200, ghế về 3. Các thao tác Postman/Console này là hướng dẫn cho người dùng; AI đã kiểm chứng tương ứng bằng MockMvc/JDBC, chưa tuyên bố người dùng đã chạy thủ công.

Test đồng thời có thể chạy bằng `.\gradlew.bat test --tests "*BookingConcurrencyTest" --rerun-tasks`; gửi thủ công liên tiếp trong Postman không thay thế test nhiều luồng. Báo cáo HTML ở `build/reports/tests/test/index.html`, XML ở `build/test-results/test/`.

### Giới hạn và phần cần người dùng review

- Giữ khóa trong lúc charge phù hợp bài tập nhưng giảm throughput trên cùng suất khi gateway chậm; chờ quá 10 giây trả 503. Không bảo đảm mọi mức tải vô hạn đều hoàn tất trước timeout.
- Test hai suất kiểm chứng không khóa toàn hệ thống; test không thay thế kiểm thử tải lớn, đa tiến trình hoặc database production.
- Hikari override chỉ dành cho H2 `50200/HYT00`; đổi database cần đánh giá lại. Không biến lỗi hệ thống khác thành hết ghế.
- Money dùng BigDecimal rồi longValueExact, không floating-point/tràn âm âm thầm. Dữ liệu vượt miền BIGINT không nằm trong bài; lỗi hệ thống vẫn ApiError 500.
- Không thêm refund, xác thực người hủy, idempotency key hoặc phân tán transaction vì đề không yêu cầu.
- [ ] Người dùng bổ sung họ tên/mã sinh viên/lớp.
- [ ] Tự đọc và giải thích transaction, lock ordering, dirty checking/flush, rollback và giới hạn charge thành công nhưng commit thất bại.
- [ ] Tự chạy lại test/Postman/H2 và ghi kết quả của bản thân nếu cần nộp.
- [ ] Review từng lựa chọn AI và điền quyết định giữ/sửa/bỏ của chính mình trong nhật ký.
- [ ] Xác nhận thông tin tự làm Intern/Fresher tại mốc 1 với giảng viên; AI không xác nhận thay.

### Nhật ký dùng AI

| # | Bạn hỏi AI điều gì | AI gợi ý gì | Bạn giữ / sửa / bỏ, vì sao |
|---|---|---|---|
| 1 | Người dùng yêu cầu audit rồi hoàn thành Junior/Junior+ theo prompt đính kèm | AI đọc repo, chạy baseline, chọn PESSIMISTIC_WRITE + transaction sau khi kiểm tra code | AI đã triển khai; **người dùng cần review và tự ghi giữ/sửa/bỏ**, chưa có xác nhận cá nhân về giải pháp |
| 2 | AI hỏi mô tả rubric còn thiếu; người dùng cung cấp đủ 16 mã và yêu cầu tiếp tục | AI lập bảng đối chiếu từng mã với phương thức và test | Người dùng xác nhận phạm vi 16/16 và tiếp tục công việc; không suy diễn thành đã tự review code |
| 3 | Prompt yêu cầu test khó, rollback thật và đồng thời có payment lỗi | AI viết fixture riêng, MockMvc/JDBC không transaction test, gateway thật, latch và timeout; thêm test flush trước lỗi | AI đã chạy test để kiểm chứng; **người dùng cần tự đọc/chạy lại và xác nhận** |
| 4 | Trong kiểm thử timeout, phát hiện HTTP 500 thay vì xử lý lỗi khóa dự kiến | AI truy log thấy Hikari đóng connection H2 khi 50200/HYT00; bổ sung override hẹp và kiểm chứng 503/rollback/request kế tiếp | Đây là quyết định sửa của AI trong phạm vi được giao; **chờ review người dùng**, không ghi người dùng đã chọn |
| 5 | Yêu cầu giữ hồi quy Intern/Fresher | AI thêm test API/SQL, sửa hai sai sót trong test mới (UTF-8 và tổng seed), giữ nguyên mã/test gốc | Kết quả tự động được ghi phía trên; **người dùng cần tự xác nhận nhật ký trước nộp** |

Nhật ký này là bản nháp từ thao tác thực tế ngày 01/12/2026 (Asia/Saigon). Không khẳng định người dùng đã tự kiểm tra, tự chọn hay chấp thuận từng giải pháp kỹ thuật.
