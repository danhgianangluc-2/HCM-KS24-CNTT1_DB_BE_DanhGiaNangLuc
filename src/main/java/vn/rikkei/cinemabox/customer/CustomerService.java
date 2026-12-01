package vn.rikkei.cinemabox.customer;

import java.util.List;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.rikkei.cinemabox.common.BadRequestException;
import vn.rikkei.cinemabox.common.DuplicateException;
import vn.rikkei.cinemabox.common.PageResponse;
import vn.rikkei.cinemabox.common.ResourceNotFoundException;

@Service
@Transactional(readOnly = true)
public class CustomerService {

    private final CustomerRepository customerRepository;

    public CustomerService(
            CustomerRepository customerRepository
    ) {
        this.customerRepository = customerRepository;
    }

    // 4.2.4a - Tạo khách hàng
    @Transactional
    public CustomerResponse create(
            CreateCustomerRequest request
    ) {

        // Kiểm tra email trùng
        if (customerRepository.existsByEmail(request.email())) {
            throw new DuplicateException(
                    "Email đã tồn tại trong hệ thống"
            );
        }

        // Tạo Entity
        Customer customer = new Customer();

        customer.setFullName(request.fullName());
        customer.setEmail(request.email());
        customer.setPhone(request.phone());

        // Mặc định STANDARD
        customer.setMemberLevel(
                request.memberLevel() == null
                        ? "STANDARD"
                        : request.memberLevel()
        );

        // Lưu vào database
        try {
            Customer saved = customerRepository
                    .saveAndFlush(customer);

            return CustomerResponse.from(saved);

        } catch (DataIntegrityViolationException ex) {
            throw new DuplicateException(
                    "Email đã tồn tại trong hệ thống"
            );
        }
    }

    // 4.2.4b - Lấy khách hàng theo ID
    public CustomerResponse getById(Long id) {

        Customer customer = customerRepository
                .findById(id)
                .orElseThrow(() ->
                        new ResourceNotFoundException(
                                "Không tìm thấy khách hàng id=" + id
                        )
                );

        return CustomerResponse.from(customer);
    }

    // 4.2.4c - Phân trang và lọc khách hàng
    public PageResponse<CustomerResponse> list(
            int page,
            int size,
            String memberLevel
    ) {

        // Kiểm tra page
        if (page < 0) {
            throw new BadRequestException(
                    "Page phải lớn hơn hoặc bằng 0"
            );
        }

        // Kiểm tra size
        if (size < 1 || size > 25) {
            throw new BadRequestException(
                    "Size phải nằm trong khoảng từ 1 đến 25"
            );
        }

        // Kiểm tra memberLevel
        if (memberLevel != null
                && !memberLevel.equals("STANDARD")
                && !memberLevel.equals("GOLD")) {

            throw new BadRequestException(
                    "MemberLevel chỉ nhận STANDARD hoặc GOLD"
            );
        }

        // Cấu hình phân trang và sắp xếp
        Pageable pageable = PageRequest.of(
                page,
                size,
                Sort.by("id").ascending()
        );

        // Xử lý số trang cực lớn, tránh tràn giới hạn offset của JPA
        if (pageable.getOffset() > Integer.MAX_VALUE) {

            long total = memberLevel == null
                    ? customerRepository.count()
                    : customerRepository.countByMemberLevel(memberLevel);

            int totalPages = (int) Math.min(
                    Integer.MAX_VALUE,
                    total / size + (total % size == 0 ? 0 : 1)
            );

            if (page >= totalPages) {
                return new PageResponse<>(
                        List.of(), page, size, total, totalPages
                );
            }

            throw new BadRequestException(
                    "Offset vượt quá giới hạn hỗ trợ"
            );
        }

        Page<Customer> customers;

        // Không truyền memberLevel: lấy tất cả
        if (memberLevel == null) {
            customers = customerRepository.findAll(pageable);
        } else {
            // Có memberLevel: lọc theo hạng thành viên
            customers = customerRepository.findByMemberLevel(
                    memberLevel,
                    pageable
            );
        }

        // Chuyển Entity sang DTO
        Page<CustomerResponse> responses =
                customers.map(CustomerResponse::from);

        return PageResponse.from(responses);
    }
}