package com.ecommerce.controller;

import com.ecommerce.entity.Category;
import com.ecommerce.entity.Inventory;
import com.ecommerce.entity.Product;
import com.ecommerce.entity.User;
import com.ecommerce.enums.Role;
import com.ecommerce.repository.CategoryRepository;
import com.ecommerce.repository.InventoryRepository;
import com.ecommerce.repository.ProductRepository;
import com.ecommerce.repository.UserRepository;
import com.ecommerce.repository.VendorRepository;
import com.ecommerce.entity.Vendor;
import com.ecommerce.enums.VendorStatus;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.WebApplicationContext;

import java.math.BigDecimal;
import java.util.List;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
public class CartControllerTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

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

    private final String testEmail = "cart_controller_user@example.com";
    private Product product;
    private UsernamePasswordAuthenticationToken auth;

    @BeforeEach
    void setUp() {
        this.mockMvc = MockMvcBuilders
                .webAppContextSetup(webApplicationContext)
                .build();

        this.auth = new UsernamePasswordAuthenticationToken(
                testEmail,
                null,
                List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER"))
        );
        SecurityContextHolder.getContext().setAuthentication(this.auth);

        User user = userRepository.findByEmail(testEmail).orElseGet(() -> {
            User u = new User();
            u.setUsername("cartControllerUser");
            u.setEmail(testEmail);
            u.setFirstname("Cart");
            u.setLastname("Tester");
            u.setPassword("$2a$10$dummyHashNotUsedDirectlyInMockAuthToken12345");
            u.setRole(Role.CUSTOMER);
            return userRepository.save(u);
        });

        User vendorUser = userRepository.findByEmail("cart_vendor@example.com").orElseGet(() -> {
            User u = new User();
            u.setUsername("cartVendorUser");
            u.setEmail("cart_vendor@example.com");
            u.setFirstname("Vendor");
            u.setLastname("User");
            u.setPassword("$2a$10$dummyHashNotUsedDirectlyInMockAuthToken12345");
            u.setRole(Role.VENDOR);
            return userRepository.save(u);
        });

        Vendor vendor = vendorRepository.findByUserId(vendorUser.getId()).orElseGet(() -> {
            Vendor v = new Vendor();
            v.setUser(vendorUser);
            v.setBusinessName("Cart Test Vendor Corp");
            v.setBusinessEmail("cart_vendor@example.com");
            v.setBusinessPhone("9876543211");
            v.setBusinessAddress("123 Test Commerce St");
            v.setStatus(VendorStatus.APPROVED);
            return vendorRepository.save(v);
        });

        Category category = categoryRepository.findByNameIgnoreCase("Cart Test Category").orElseGet(() -> {
            Category c = new Category();
            c.setName("Cart Test Category");
            c.setDescription("Testing Category");
            return categoryRepository.save(c);
        });

        product = new Product();
        product.setName("Cart Test Headphones");
        product.setDescription("Wireless Headphones");
        product.setPrice(new BigDecimal("199.99"));
        product.setActive(true);
        product.setCategory(category);
        product.setVendor(vendor);
        product = productRepository.save(product);

        Inventory inventory = new Inventory();
        inventory.setProduct(product);
        inventory.setQuantity(20);
        inventory.setLowStockThreshold(3);
        inventoryRepository.save(inventory);
    }

    @Test
    @DisplayName("GET /api/cart returns empty cart initially")
    void testGetCart_InitialEmpty() throws Exception {
        mockMvc.perform(get("/api/cart")
                        .principal(auth)
                        .contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalItems").value(0))
                .andExpect(jsonPath("$.totalAmount").value(0))
                .andExpect(jsonPath("$.items").isEmpty());
    }

    @Test
    @DisplayName("POST /api/cart/add adds item and calculates total")
    void testAddToCart_Success() throws Exception {
        String requestJson = String.format("""
                {
                    "productId": %d,
                    "quantity": 2
                }
                """, product.getId());

        mockMvc.perform(post("/api/cart/add")
                        .principal(auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.totalItems").value(2))
                .andExpect(jsonPath("$.totalAmount").value(399.98))
                .andExpect(jsonPath("$.items[0].productName").value("Cart Test Headphones"))
                .andExpect(jsonPath("$.items[0].quantity").value(2));
    }

    @Test
    @DisplayName("POST /api/cart/add rejects negative or zero quantity with 400 Bad Request")
    void testAddToCart_InvalidQuantity() throws Exception {
        String requestJson = String.format("""
                {
                    "productId": %d,
                    "quantity": 0
                }
                """, product.getId());

        mockMvc.perform(post("/api/cart/add")
                        .principal(auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400));
    }

    @Test
    @DisplayName("DELETE /api/cart/clear empties the user cart")
    void testClearCart() throws Exception {
        // First add item
        String addJson = String.format("""
                {
                    "productId": %d,
                    "quantity": 1
                }
                """, product.getId());

        mockMvc.perform(post("/api/cart/add")
                        .principal(auth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(addJson))
                .andExpect(status().isCreated());

        // Now clear
        mockMvc.perform(delete("/api/cart/clear").principal(auth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalItems").value(0))
                .andExpect(jsonPath("$.items").isEmpty());
    }
}
