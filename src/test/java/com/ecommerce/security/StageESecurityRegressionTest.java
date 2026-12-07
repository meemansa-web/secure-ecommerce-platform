package com.ecommerce.security;

import com.ecommerce.dto.request.AddToCartRequest;
import com.ecommerce.dto.request.CreateOrderRequest;
import com.ecommerce.dto.request.OrderItemRequest;
import com.ecommerce.dto.response.OrderResponse;
import com.ecommerce.entity.Category;
import com.ecommerce.entity.Inventory;
import com.ecommerce.entity.Product;
import com.ecommerce.entity.User;
import com.ecommerce.entity.Vendor;
import com.ecommerce.enums.Role;
import com.ecommerce.enums.VendorStatus;
import com.ecommerce.repository.*;
import com.ecommerce.service.CartService;
import com.ecommerce.service.EmailSenderService;
import com.ecommerce.service.OrderService;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.util.Date;
import java.util.List;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.doThrow;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
class StageESecurityRegressionTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    @Qualifier("springSecurityFilterChain")
    private Filter springSecurityFilterChain;

    private MockMvc mockMvc;

    @Autowired
    private UserRepository userRepository;
    @Autowired
    private VendorRepository vendorRepository;
    @Autowired
    private CategoryRepository categoryRepository;
    @Autowired
    private ProductRepository productRepository;
    @Autowired
    private InventoryRepository inventoryRepository;
    @Autowired
    private CartRepository cartRepository;
    @Autowired
    private CartItemRepository cartItemRepository;
    @Autowired
    private OrderRepository orderRepository;
    @Autowired
    private OtpVerificationRepository otpVerificationRepository;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private CartService cartService;
    @Autowired
    private OrderService orderService;
    @Autowired
    private JwtService jwtService;
    @Autowired
    private CustomerUserDetailService userDetailService;

    @MockitoBean
    private EmailSenderService emailSenderService;

    @Value("${jwt.secret}")
    private String jwtSecret;

    private User customerA;
    private User customerB;
    private OrderResponse customerBOrder;

    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders
                .webAppContextSetup(webApplicationContext)
                .addFilters(springSecurityFilterChain)
                .build();

        cleanup();

        customerA = createUser("stagee_cust_a", "stagee_cust_a@example.com", "9000001001", Role.CUSTOMER);
        customerB = createUser("stagee_cust_b", "stagee_cust_b@example.com", "9000001002", Role.CUSTOMER);
        User vendorUser = createUser("stagee_vend", "stagee_vend@example.com", "9000001003", Role.VENDOR);

        Vendor vendor = new Vendor();
        vendor.setUser(vendorUser);
        vendor.setBusinessName("StageE Vendor");
        vendor.setBusinessEmail("stagee_vend@example.com");
        vendor.setBusinessPhone("9000001003");
        vendor.setBusinessAddress("100 Market Rd");
        vendor.setStatus(VendorStatus.APPROVED);
        vendor = vendorRepository.save(vendor);

        Category category = new Category();
        category.setName("StageE Category");
        category.setDescription("StageE");
        category.setActive(true);
        category = categoryRepository.save(category);

        Product product = new Product();
        product.setName("StageE Product");
        product.setDescription("Item");
        product.setPrice(new BigDecimal("199.00"));
        product.setActive(true);
        product.setCategory(category);
        product.setVendor(vendor);
        product = productRepository.save(product);

        Inventory inventory = new Inventory();
        inventory.setProduct(product);
        inventory.setQuantity(10);
        inventory.setLowStockThreshold(2);
        inventoryRepository.save(inventory);

        AddToCartRequest cartReq = new AddToCartRequest();
        cartReq.setProductId(product.getId());
        cartReq.setQuantity(1);
        cartService.addToCart(customerB.getEmail(), cartReq);

        CreateOrderRequest orderReq = new CreateOrderRequest();
        orderReq.setItems(List.of(new OrderItemRequest(product.getId(), 1)));
        orderReq.setShippingAddress("42 Private Street, Mumbai");
        orderReq.setPaymentMethod("COD");
        customerBOrder = orderService.createOrder(customerB.getEmail(), orderReq);
    }

    @AfterEach
    void tearDown() {
        cleanup();
    }

    private void cleanup() {
        otpVerificationRepository.deleteAll();
        orderRepository.deleteAll();
        cartItemRepository.deleteAll();
        cartRepository.deleteAll();
        inventoryRepository.deleteAll();
        productRepository.deleteAll();
        categoryRepository.deleteAll();
        vendorRepository.deleteAll();
        userRepository.findByEmail("stagee_cust_a@example.com").ifPresent(userRepository::delete);
        userRepository.findByEmail("stagee_cust_b@example.com").ifPresent(userRepository::delete);
        userRepository.findByEmail("stagee_vend@example.com").ifPresent(userRepository::delete);
    }

    private User createUser(String username, String email, String phone, Role role) {
        User u = new User();
        u.setUsername(username);
        u.setEmail(email);
        u.setPhoneNumber(phone);
        u.setFirstname("Test");
        u.setLastname("User");
        u.setPassword(passwordEncoder.encode("StrongPass123!"));
        u.setRole(role);
        u.setEnabled(true);
        u.setAccountLocaked(false);
        return userRepository.save(u);
    }

    @Test
    @DisplayName("Expired, malformed, and signature-tampered JWTs are rejected with HTTP 401")
    void testInvalidJwtVariantsRejected() throws Exception {
        String expiredToken = Jwts.builder()
                .subject(customerA.getEmail())
                .claim("tv", customerA.getTokenVersion())
                .issuedAt(new Date(System.currentTimeMillis() - 120_000))
                .expiration(new Date(System.currentTimeMillis() - 60_000))
                .signWith(Keys.hmacShaKeyFor(Decoders.BASE64.decode(jwtSecret.trim())))
                .compact();

        mockMvc.perform(get("/api/user/me")
                        .header("Authorization", "Bearer " + expiredToken))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(get("/api/user/me")
                        .header("Authorization", "Bearer not-a-valid-jwt-token"))
                .andExpect(status().isUnauthorized());

        String valid = jwtService.generateToken(userDetailService.loadUserByUsername(customerA.getEmail()), customerA.getTokenVersion());
        String tampered = valid.substring(0, valid.length() - 2) + (valid.endsWith("A") ? "B" : "A");
        mockMvc.perform(get("/api/user/me")
                        .header("Authorization", "Bearer " + tampered))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("Cross-customer order inspection is blocked without exposing another user's order")
    void testCrossCustomerOrderIsolation() throws Exception {
        String customerAToken = jwtService.generateToken(
                userDetailService.loadUserByUsername(customerA.getEmail()),
                customerA.getTokenVersion()
        );

        mockMvc.perform(get("/api/customer/orders/" + customerBOrder.getId())
                        .header("Authorization", "Bearer " + customerAToken))
                .andExpect(status().isBadRequest())
                .andExpect(content().string(org.hamcrest.Matchers.not(containsString("42 Private Street"))));
    }

    @Test
    @DisplayName("OTP resend within cooldown returns HTTP 429 and transport failure returns HTTP 503")
    void testOtpCooldown429AndTransportFailure503() throws Exception {
        doNothing().when(emailSenderService).sendOtpEmail(anyString(), anyString());

        String payload = """
                {"identifier": "stagee_cust_a@example.com", "purpose": "LOGIN"}
                """;

        mockMvc.perform(post("/api/auth/otp/send")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/auth/otp/send")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.status").value(429))
                .andExpect(jsonPath("$.message").value(containsString("wait")));

        doThrow(new IllegalStateException("SMTP unavailable"))
                .when(emailSenderService).sendOtpEmail(anyString(), anyString());

        String payloadB = """
                {"identifier": "stagee_cust_b@example.com", "purpose": "LOGIN"}
                """;
        mockMvc.perform(post("/api/auth/otp/send")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payloadB))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value(503));
    }

    @RestController
    static class StubAuthEndpoint {
        @PostMapping("/api/auth/login")
        public String login() {
            return "ok";
        }
    }

    @Test
    @DisplayName("AuthRateLimitFilter integrates with MockMvc filter chain to return HTTP 429 and Retry-After")
    void testRateLimitFilterMockMvcChain() throws Exception {
        MockMvc limitedMvc = MockMvcBuilders
                .standaloneSetup(new StubAuthEndpoint())
                .addFilters(new AuthRateLimitFilter(2))
                .build();

        limitedMvc.perform(post("/api/auth/login")).andExpect(status().isOk());
        limitedMvc.perform(post("/api/auth/login")).andExpect(status().isOk());
        limitedMvc.perform(post("/api/auth/login"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"))
                .andExpect(jsonPath("$.status").value(429));
    }

    @Test
    @DisplayName("AuthRateLimitFilter cannot be bypassed by spoofed forwarding headers or URI path variations")
    void testRateLimiterBlocksUriAndHeaderBypassAttempts() throws Exception {
        MockMvc limitedMvc = MockMvcBuilders
                .standaloneSetup(new StubAuthEndpoint())
                .addFilters(new AuthRateLimitFilter(2))
                .build();

        limitedMvc.perform(post("/api/auth/login").header("X-Forwarded-For", "198.51.100.10"))
                .andExpect(status().isOk());
        limitedMvc.perform(post("/api/auth/login").header("Forwarded", "for=198.51.100.20"))
                .andExpect(status().isOk());

        // Same client remoteAddr with different X-Forwarded-For and URI variations must hit the normalized bucket
        limitedMvc.perform(post("/api/auth/login").header("X-Forwarded-For", "203.0.113.99"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"));

        limitedMvc.perform(post("/api/auth/login/"))
                .andExpect(status().isTooManyRequests());

        limitedMvc.perform(post("/api/auth/login")
                        .with(req -> { req.setRequestURI("//api/auth/login"); return req; }))
                .andExpect(status().isTooManyRequests());

        limitedMvc.perform(post("/api/auth/login")
                        .with(req -> { req.setRequestURI("/api/auth/login;jsessionid=spoof"); return req; }))
                .andExpect(status().isTooManyRequests());

        limitedMvc.perform(post("/api/auth/login")
                        .with(req -> { req.setRequestURI("/api/v1/../auth/login"); return req; }))
                .andExpect(status().isTooManyRequests());
    }
}
