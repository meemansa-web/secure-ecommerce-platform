package com.ecommerce.security;

import com.ecommerce.dto.request.AddToCartRequest;
import com.ecommerce.dto.request.ChangePasswordRequest;
import com.ecommerce.dto.request.CreateOrderRequest;
import com.ecommerce.dto.request.InventoryRequest;
import com.ecommerce.dto.request.OrderItemRequest;
import com.ecommerce.dto.request.ProductRequest;
import com.ecommerce.dto.request.SendOtpRequest;
import com.ecommerce.dto.request.VerifyOtpLoginRequest;
import com.ecommerce.dto.response.AuthResponse;
import com.ecommerce.dto.response.ProductResponse;
import com.ecommerce.entity.Category;
import com.ecommerce.entity.OtpVerification;
import com.ecommerce.entity.User;
import com.ecommerce.entity.Vendor;
import com.ecommerce.enums.Role;
import com.ecommerce.enums.VendorStatus;
import com.ecommerce.exception.ProductNotFoundException;
import com.ecommerce.repository.CartItemRepository;
import com.ecommerce.repository.CartRepository;
import com.ecommerce.repository.CategoryRepository;
import com.ecommerce.repository.InventoryRepository;
import com.ecommerce.repository.OrderRepository;
import com.ecommerce.repository.OtpVerificationRepository;
import com.ecommerce.repository.ProductRepository;
import com.ecommerce.repository.UserRepository;
import com.ecommerce.repository.VendorRepository;
import com.ecommerce.service.CartService;
import com.ecommerce.service.EmailSenderService;
import com.ecommerce.service.InventoryService;
import com.ecommerce.service.OrderService;
import com.ecommerce.service.OtpHashService;
import com.ecommerce.service.OtpService;
import com.ecommerce.service.ProductService;
import jakarta.servlet.Filter;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
public class StageBSecurityIntegrationTest {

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
    private JwtService jwtService;

    @Autowired
    private CustomerUserDetailService userDetailService;

    @Autowired
    private OtpService otpService;

    @Autowired
    private ProductService productService;

    @Autowired
    private InventoryService inventoryService;

    @Autowired
    private CartService cartService;

    @Autowired
    private OrderService orderService;

    @MockitoBean
    private EmailSenderService emailSenderService;

    private User customerA;
    private User customerB;
    private User vendorUserA;
    private User vendorUserB;
    private User pendingVendorUser;
    private User adminUser;
    private Vendor vendorA;
    private Vendor vendorB;
    private Vendor pendingVendor;
    private Category activeCategory;

    @BeforeEach
    void setUp() {
        cleanUpDatabase();

        this.mockMvc = MockMvcBuilders
                .webAppContextSetup(webApplicationContext)
                .addFilters(springSecurityFilterChain)
                .build();

        customerA = createUser("sec_cust_a", "sec_cust_a@example.com", Role.CUSTOMER, true, false);
        customerB = createUser("sec_cust_b", "sec_cust_b@example.com", Role.CUSTOMER, true, false);
        vendorUserA = createUser("sec_vend_a", "sec_vend_a@example.com", Role.VENDOR, true, false);
        vendorUserB = createUser("sec_vend_b", "sec_vend_b@example.com", Role.VENDOR, true, false);
        pendingVendorUser = createUser("sec_vend_pend", "sec_vend_pend@example.com", Role.VENDOR, true, false);
        adminUser = createUser("sec_admin", "sec_admin@example.com", Role.ADMIN, true, false);

        vendorA = createVendor(vendorUserA, "Vendor A Corp", "vend_a@biz.example", VendorStatus.APPROVED);
        vendorB = createVendor(vendorUserB, "Vendor B Corp", "vend_b@biz.example", VendorStatus.APPROVED);
        pendingVendor = createVendor(pendingVendorUser, "Pending Vendor Corp", "vend_p@biz.example", VendorStatus.PENDING);

        activeCategory = new Category();
        activeCategory.setName("StageB Electronics");
        activeCategory.setDescription("Security Test Category");
        activeCategory.setActive(true);
        activeCategory = categoryRepository.save(activeCategory);
    }

    @AfterEach
    void tearDown() {
        cleanUpDatabase();
    }

    private void cleanUpDatabase() {
        otpVerificationRepository.deleteAll();
        orderRepository.deleteAll();
        cartItemRepository.deleteAll();
        cartRepository.deleteAll();
        inventoryRepository.deleteAll();
        productRepository.deleteAll();
        categoryRepository.deleteAll();
        vendorRepository.deleteAll();
        userRepository.deleteAll();
    }

    private User createUser(String username, String email, Role role, boolean enabled, boolean locked) {
        User u = new User();
        u.setUsername(username);
        u.setEmail(email);
        u.setFirstname("Test");
        u.setLastname("User");
        u.setPassword(passwordEncoder.encode("StrongPass123!"));
        u.setRole(role);
        u.setEnabled(enabled);
        u.setAccountLocaked(locked);
        return userRepository.save(u);
    }

    private Vendor createVendor(User user, String name, String bizEmail, VendorStatus status) {
        Vendor v = new Vendor();
        v.setUser(user);
        v.setBusinessName(name);
        v.setBusinessEmail(bizEmail);
        v.setBusinessPhone("9876543210");
        v.setBusinessAddress("100 Market St");
        v.setStatus(status);
        return vendorRepository.save(v);
    }

    private String issueJwtFor(User user) {
        return jwtService.generateToken(
                userDetailService.loadUserByUsername(user.getEmail()),
                user.getTokenVersion()
        );
    }

    @Test
    @DisplayName("Disabled and locked accounts cannot access protected APIs using previously issued JWTs")
    void testDisabledAndLockedJwtRejected() throws Exception {
        String token = issueJwtFor(customerA);

        // Active user succeeds
        mockMvc.perform(get("/api/user/me")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isOk());

        // Disable user -> existing JWT must be rejected with 403
        customerA.setEnabled(false);
        userRepository.save(customerA);

        mockMvc.perform(get("/api/user/me")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));

        // Re-enable and lock user -> existing JWT must be rejected with 403
        customerA.setEnabled(true);
        customerA.setAccountLocaked(true);
        userRepository.save(customerA);

        mockMvc.perform(get("/api/user/me")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.status").value(403));
    }

    @Test
    @DisplayName("Customer password change verifies current password, updates hash, and invalidates prior JWTs")
    void testCustomerPasswordChangeAndTokenInvalidation() throws Exception {
        String oldJwt = issueJwtFor(customerA);

        // Wrong current password rejected
        String wrongCurrentJson = """
                {
                    "currentPassword": "WrongPassword!",
                    "newPassword": "NewStrongPass456!",
                    "confirmPassword": "NewStrongPass456!"
                }
                """;
        mockMvc.perform(put("/api/customer/change-password")
                        .header("Authorization", "Bearer " + oldJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(wrongCurrentJson))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Current password is incorrect"));

        // Valid current password updates password & increments tokenVersion
        String validChangeJson = """
                {
                    "currentPassword": "StrongPass123!",
                    "newPassword": "NewStrongPass456!",
                    "confirmPassword": "NewStrongPass456!"
                }
                """;
        mockMvc.perform(put("/api/customer/change-password")
                        .header("Authorization", "Bearer " + oldJwt)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(validChangeJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Password changed successfully"));

        // Prior JWT must now be rejected with 401
        mockMvc.perform(get("/api/user/me")
                        .header("Authorization", "Bearer " + oldJwt))
                .andExpect(status().isUnauthorized());

        // Login with old password fails; login with new password succeeds
        String oldLoginJson = """
                {
                    "email": "sec_cust_a@example.com",
                    "password": "StrongPass123!"
                }
                """;
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(oldLoginJson))
                .andExpect(status().isUnauthorized());

        String newLoginJson = """
                {
                    "email": "sec_cust_a@example.com",
                    "password": "NewStrongPass456!"
                }
                """;
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(newLoginJson))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.accessToken").isNotEmpty());
    }

    @Test
    @DisplayName("RBAC enforces public read-only catalog and strict role boundaries")
    void testRbacAndEndpointAuthorization() throws Exception {
        String customerJwt = issueJwtFor(customerA);
        String vendorJwt = issueJwtFor(vendorUserA);
        String adminJwt = issueJwtFor(adminUser);

        // Public GET catalog endpoints allowed
        mockMvc.perform(get("/api/products")).andExpect(status().isOk());
        mockMvc.perform(get("/api/categories")).andExpect(status().isOk());

        // Unauthenticated protected endpoints return 401
        mockMvc.perform(get("/api/cart")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/products")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/admin/customers")).andExpect(status().isUnauthorized());

        // Customer blocked from admin and vendor endpoints (403)
        mockMvc.perform(get("/api/admin/customers")
                        .header("Authorization", "Bearer " + customerJwt))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/vendor/products")
                        .header("Authorization", "Bearer " + customerJwt))
                .andExpect(status().isForbidden());

        // Vendor and Admin blocked from customer and cart endpoints (403)
        mockMvc.perform(get("/api/customer/orders")
                        .header("Authorization", "Bearer " + vendorJwt))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/cart")
                        .header("Authorization", "Bearer " + vendorJwt))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/cart")
                        .header("Authorization", "Bearer " + adminJwt))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("Vendor approval and cross-tenant product, inventory, cart, and order isolation are enforced")
    void testVendorApprovalAndCrossTenantIsolation() {
        // Pending vendor cannot create product or set inventory
        ProductRequest req = new ProductRequest();
        req.setName("Pending Widget");
        req.setDescription("Not approved yet");
        req.setPrice(new BigDecimal("199.00"));
        req.setCategoryId(activeCategory.getId());

        assertThrows(IllegalArgumentException.class,
                () -> productService.createProduct(pendingVendorUser.getEmail(), req));

        // Approved Vendor A creates product and sets stock
        req.setName("Vendor A Watch");
        ProductResponse prodA = productService.createProduct(vendorUserA.getEmail(), req);
        InventoryRequest invReq = new InventoryRequest();
        invReq.setQuantity(10);
        invReq.setLowStockThreshold(2);
        inventoryService.setInventory(vendorUserA.getEmail(), prodA.getId(), invReq);

        // Cross-tenant: Vendor B cannot read, update, deactivate, or manage inventory of Vendor A's product
        assertThrows(ProductNotFoundException.class,
                () -> productService.getVendorProductById(vendorUserB.getEmail(), prodA.getId()));
        assertThrows(ProductNotFoundException.class,
                () -> productService.updateVendorProduct(vendorUserB.getEmail(), prodA.getId(), req));
        assertThrows(ProductNotFoundException.class,
                () -> productService.deactivateProduct(vendorUserB.getEmail(), prodA.getId()));
        assertThrows(ProductNotFoundException.class,
                () -> inventoryService.getInventory(vendorUserB.getEmail(), prodA.getId()));
        InventoryRequest maliciousInvReq = new InventoryRequest();
        maliciousInvReq.setQuantity(50);
        maliciousInvReq.setLowStockThreshold(5);
        assertThrows(ProductNotFoundException.class,
                () -> inventoryService.setInventory(vendorUserB.getEmail(), prodA.getId(), maliciousInvReq));

        // Customer A adds to cart and places order
        var cartA = cartService.addToCart(customerA.getEmail(), new AddToCartRequest(prodA.getId(), 2));
        Long cartItemIdA = cartA.getItems().get(0).getId();

        // Customer B cannot remove Customer A's cart item
        assertThrows(IllegalArgumentException.class,
                () -> cartService.removeCartItem(customerB.getEmail(), cartItemIdA));

        CreateOrderRequest orderReq = new CreateOrderRequest();
        orderReq.setShippingAddress("221B Baker St");
        orderReq.setPaymentMethod("CARD");
        orderReq.setItems(List.of(new OrderItemRequest(prodA.getId(), 2)));

        var orderA = orderService.createOrder(customerA.getEmail(), orderReq);
        assertEquals(8, inventoryRepository.findByProductId(prodA.getId()).orElseThrow().getQuantity());

        // Customer B cannot read Customer A's order
        assertThrows(IllegalArgumentException.class,
                () -> orderService.getCustomerOrderById(customerB.getEmail(), orderA.getId()));
    }

    @Test
    @DisplayName("Concurrent OTP verification allows at most one thread to consume the OTP")
    void testConcurrentOtpVerificationConsumesOnlyOnce() throws Exception {
        otpService.sendLoginOtp(new SendOtpRequest(customerA.getEmail(), "LOGIN"));

        ArgumentCaptor<String> otpCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailSenderService).sendOtpEmail(eq(customerA.getEmail()), otpCaptor.capture());
        String otpCode = otpCaptor.getValue();

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);

        Callable<Boolean> task = () -> {
            ready.countDown();
            go.await();
            try {
                AuthResponse resp = otpService.verifyOtpAndLogin(new VerifyOtpLoginRequest(customerA.getEmail(), otpCode));
                return resp != null && resp.getAccessToken() != null;
            } catch (Exception e) {
                return false;
            }
        };

        Future<Boolean> f1 = pool.submit(task);
        Future<Boolean> f2 = pool.submit(task);
        ready.await();
        go.countDown();

        List<Boolean> outcomes = new ArrayList<>();
        outcomes.add(f1.get());
        outcomes.add(f2.get());
        pool.shutdown();

        long successes = outcomes.stream().filter(Boolean::booleanValue).count();
        assertEquals(1, successes, "Exactly one concurrent verification must succeed");
    }

    @Test
    @DisplayName("Expired OTP, unsupported purpose, and disabled user OTP verification are rejected")
    void testOtpExpiryPurposeAndAccountStatusValidation() {
        otpService.sendLoginOtp(new SendOtpRequest(customerA.getEmail(), "LOGIN"));

        ArgumentCaptor<String> otpCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailSenderService).sendOtpEmail(eq(customerA.getEmail()), otpCaptor.capture());
        String otpCode = otpCaptor.getValue();

        // Unsupported purpose rejected
        assertThrows(IllegalArgumentException.class,
                () -> otpService.sendLoginOtp(new SendOtpRequest(customerA.getEmail(), "RESET")));
        assertThrows(IllegalArgumentException.class,
                () -> otpService.verifyOtpAndLogin(new VerifyOtpLoginRequest(customerA.getEmail(), otpCode, "RESET")));

        // Disabled user cannot verify previously sent OTP
        customerA.setEnabled(false);
        userRepository.save(customerA);
        assertThrows(IllegalArgumentException.class,
                () -> otpService.verifyOtpAndLogin(new VerifyOtpLoginRequest(customerA.getEmail(), otpCode)));

        // Re-enable user, expire OTP in DB, verify rejected
        customerA.setEnabled(true);
        userRepository.save(customerA);
        OtpVerification stored = otpVerificationRepository
                .findTopByIdentifierAndPurposeOrderByCreatedAtDesc(customerA.getEmail(), "LOGIN")
                .orElseThrow();
        stored.setExpiryTime(LocalDateTime.now().minusMinutes(1));
        otpVerificationRepository.save(stored);

        IllegalArgumentException expEx = assertThrows(
                IllegalArgumentException.class,
                () -> otpService.verifyOtpAndLogin(new VerifyOtpLoginRequest(customerA.getEmail(), otpCode))
        );
        assertTrue(expEx.getMessage().contains("expired"));
    }

    @Test
    @DisplayName("OtpHashService rejects reusing JWT_SECRET as OTP_SECRET")
    void testOtpHashServiceRejectsJwtSecretReuse() {
        String sameKey = Base64.getEncoder().encodeToString(new byte[32]);
        OtpHashService hashService = new OtpHashService();
        ReflectionTestUtils.setField(hashService, "otpSecret", sameKey);
        ReflectionTestUtils.setField(hashService, "jwtSecret", sameKey);

        assertThrows(IllegalStateException.class,
                () -> ReflectionTestUtils.invokeMethod(hashService, "validateConfiguration"));
    }

    @Test
    @DisplayName("Concurrent failed OTP attempts cannot bypass MAX_ATTEMPTS=5 or affect a newly issued OTP")
    void testConcurrentFailedOtpAttemptsAndNewOtpIsolation() throws Exception {
        otpService.sendLoginOtp(new SendOtpRequest(customerA.getEmail(), "LOGIN"));

        ArgumentCaptor<String> otpCaptor = ArgumentCaptor.forClass(String.class);
        verify(emailSenderService).sendOtpEmail(eq(customerA.getEmail()), otpCaptor.capture());
        String validCode = otpCaptor.getValue();
        String wrongCode = validCode.equals("000000") ? "111111" : "000000";

        int threadCount = 6;
        ExecutorService pool = Executors.newFixedThreadPool(threadCount);
        CountDownLatch ready = new CountDownLatch(threadCount);
        CountDownLatch go = new CountDownLatch(1);

        List<Future<Boolean>> futures = new ArrayList<>();
        for (int i = 0; i < threadCount; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                go.await();
                try {
                    otpService.verifyOtpAndLogin(new VerifyOtpLoginRequest(customerA.getEmail(), wrongCode));
                    return true;
                } catch (IllegalArgumentException e) {
                    return false;
                }
            }));
        }

        ready.await();
        go.countDown();
        for (Future<Boolean> f : futures) {
            assertFalse(f.get());
        }
        pool.shutdown();

        OtpVerification exhausted = otpVerificationRepository
                .findTopByIdentifierAndPurposeOrderByCreatedAtDescIdDesc(customerA.getEmail(), "LOGIN")
                .orElseThrow();
        assertEquals(5, exhausted.getAttempts());

        // Even with the right code, exhausted OTP is rejected
        assertThrows(IllegalArgumentException.class,
                () -> otpService.verifyOtpAndLogin(new VerifyOtpLoginRequest(customerA.getEmail(), validCode)));

        // When a new OTP is issued for customerA after exhaustion, it starts fresh with attempts=0
        otpService.sendLoginOtp(new SendOtpRequest(customerA.getEmail(), "LOGIN"));
        OtpVerification freshForA = otpVerificationRepository
                .findTopByIdentifierAndPurposeOrderByCreatedAtDescIdDesc(customerA.getEmail(), "LOGIN")
                .orElseThrow();
        assertNotEquals(exhausted.getId(), freshForA.getId());
        assertEquals(0, freshForA.getAttempts());
        assertFalse(freshForA.isVerified());
    }

    @Test
    @DisplayName("Concurrent order placement enforces pessimistic inventory lock and prevents overselling")
    void testConcurrentOrderPlacementPreventsOverselling() throws Exception {
        ProductRequest req = new ProductRequest();
        req.setName("Limited Edition Jacket");
        req.setDescription("Only 10 in stock");
        req.setPrice(new BigDecimal("250.00"));
        req.setCategoryId(activeCategory.getId());
        ProductResponse prod = productService.createProduct(vendorUserA.getEmail(), req);

        InventoryRequest invReq = new InventoryRequest();
        invReq.setQuantity(10);
        invReq.setLowStockThreshold(3);
        inventoryService.setInventory(vendorUserA.getEmail(), prod.getId(), invReq);

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch go = new CountDownLatch(1);

        Callable<Boolean> orderForA = () -> {
            ready.countDown();
            go.await();
            try {
                CreateOrderRequest o = new CreateOrderRequest();
                o.setShippingAddress("101 First Ave");
                o.setPaymentMethod("CARD");
                o.setItems(List.of(new OrderItemRequest(prod.getId(), 6)));
                orderService.createOrder(customerA.getEmail(), o);
                return true;
            } catch (Exception e) {
                return false;
            }
        };

        Callable<Boolean> orderForB = () -> {
            ready.countDown();
            go.await();
            try {
                CreateOrderRequest o = new CreateOrderRequest();
                o.setShippingAddress("202 Second Ave");
                o.setPaymentMethod("UPI");
                o.setItems(List.of(new OrderItemRequest(prod.getId(), 6)));
                orderService.createOrder(customerB.getEmail(), o);
                return true;
            } catch (Exception e) {
                return false;
            }
        };

        Future<Boolean> r1 = pool.submit(orderForA);
        Future<Boolean> r2 = pool.submit(orderForB);
        ready.await();
        go.countDown();

        int successes = (r1.get() ? 1 : 0) + (r2.get() ? 1 : 0);
        pool.shutdown();

        assertEquals(1, successes, "Exactly one concurrent 6-unit order should succeed when stock is 10");
        int remainingStock = inventoryRepository.findByProductId(prod.getId()).orElseThrow().getQuantity();
        assertEquals(4, remainingStock);
    }

    @Test
    @DisplayName("Public inventory endpoint hides internal inventoryId, lowStockThreshold, timestamps, and bulk quantity")
    void testPublicInventoryEndpointDoesNotExposeConfidentialFields() throws Exception {
        ProductRequest req = new ProductRequest();
        req.setName("Bulk Stock Item");
        req.setDescription("Plenty in stock");
        req.setPrice(new BigDecimal("99.00"));
        req.setCategoryId(activeCategory.getId());
        ProductResponse prod = productService.createProduct(vendorUserA.getEmail(), req);

        InventoryRequest invReq = new InventoryRequest();
        invReq.setQuantity(50);
        invReq.setLowStockThreshold(5);
        inventoryService.setInventory(vendorUserA.getEmail(), prod.getId(), invReq);

        mockMvc.perform(get("/api/inventory/product/" + prod.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.productId").value(prod.getId()))
                .andExpect(jsonPath("$.inStock").value(true))
                .andExpect(jsonPath("$.lowStock").value(false))
                .andExpect(jsonPath("$.inventoryId").doesNotExist())
                .andExpect(jsonPath("$.lowStockThreshold").doesNotExist())
                .andExpect(jsonPath("$.quantity").doesNotExist())
                .andExpect(jsonPath("$.createdAt").doesNotExist())
                .andExpect(jsonPath("$.updatedAt").doesNotExist());
    }
}
