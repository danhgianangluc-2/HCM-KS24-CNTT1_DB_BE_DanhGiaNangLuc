package vn.rikkei.cinemabox.customer;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import vn.rikkei.cinemabox.common.PageResponse;

@RestController
@RequestMapping("/api/customers")
public class CustomerController {

    private final CustomerService customerService;

    public CustomerController(
            CustomerService customerService
    ) {
        this.customerService = customerService;
    }

    // 4.2.4a - Tạo khách hàng
    @PostMapping
    public ResponseEntity<CustomerResponse> create(
            @Valid @RequestBody CreateCustomerRequest request
    ) {

        CustomerResponse created =
                customerService.create(request);

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(created);
    }

    // 4.2.4b - Lấy khách hàng theo ID
    @GetMapping("/{id}")
    public CustomerResponse getById(
            @PathVariable Long id
    ) {
        return customerService.getById(id);
    }

    // 4.2.4c - Phân trang và lọc
    @GetMapping
    public PageResponse<CustomerResponse> list(

            @RequestParam(defaultValue = "0")
            int page,

            @RequestParam(defaultValue = "6")
            int size,

            @RequestParam(required = false)
            String memberLevel

    ) {

        return customerService.list(
                page,
                size,
                memberLevel
        );
    }
}