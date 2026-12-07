package com.ecommerce.service;

import com.ecommerce.dto.request.AddToCartRequest;
import com.ecommerce.dto.request.UpdateCartItemRequest;
import com.ecommerce.dto.response.CartResponse;
import com.ecommerce.entity.Cart;
import com.ecommerce.entity.CartItem;
import com.ecommerce.entity.Category;
import com.ecommerce.entity.Inventory;
import com.ecommerce.entity.Product;
import com.ecommerce.entity.User;
import com.ecommerce.enums.Role;
import com.ecommerce.repository.CartItemRepository;
import com.ecommerce.repository.CartRepository;
import com.ecommerce.repository.InventoryRepository;
import com.ecommerce.repository.ProductRepository;
import com.ecommerce.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
public class CartServiceTest {

    @Mock
    private CartRepository cartRepository;

    @Mock
    private CartItemRepository cartItemRepository;

    @Mock
    private ProductRepository productRepository;

    @Mock
    private InventoryRepository inventoryRepository;

    @Mock
    private UserRepository userRepository;

    @InjectMocks
    private CartServiceImpl cartService;

    private User testUser;
    private User otherUser;
    private Product testProduct;
    private Inventory testInventory;
    private Cart testCart;

    @BeforeEach
    void setUp() {
        testUser = new User();
        ReflectionTestUtils.setField(testUser, "id", 1L);
        testUser.setEmail("customer@example.com");
        testUser.setUsername("testcustomer");
        testUser.setRole(Role.CUSTOMER);

        otherUser = new User();
        ReflectionTestUtils.setField(otherUser, "id", 2L);
        otherUser.setEmail("other@example.com");
        otherUser.setUsername("otheruser");
        otherUser.setRole(Role.CUSTOMER);

        Category category = new Category();
        ReflectionTestUtils.setField(category, "id", 10L);
        category.setName("Electronics");

        testProduct = new Product();
        ReflectionTestUtils.setField(testProduct, "id", 100L);
        testProduct.setName("Smartphone");
        testProduct.setPrice(new BigDecimal("499.99"));
        testProduct.setActive(true);
        testProduct.setCategory(category);

        testInventory = new Inventory();
        ReflectionTestUtils.setField(testInventory, "id", 50L);
        testInventory.setProduct(testProduct);
        testInventory.setQuantity(10);

        testCart = new Cart(testUser);
        testCart.setId(200L);
    }

    @Test
    @DisplayName("getCart creates an empty cart if one does not exist for the user")
    void testGetCart_CreatesEmptyCart() {
        when(userRepository.findByEmail("customer@example.com")).thenReturn(Optional.of(testUser));
        when(cartRepository.findByUserId(1L)).thenReturn(Optional.empty());
        when(cartRepository.save(any(Cart.class))).thenAnswer(invocation -> {
            Cart c = invocation.getArgument(0);
            c.setId(200L);
            return c;
        });

        CartResponse response = cartService.getCart("customer@example.com");

        assertNotNull(response);
        assertEquals(200L, response.getId());
        assertEquals(1L, response.getUserId());
        assertEquals(0, response.getTotalItems());
        assertEquals(BigDecimal.ZERO, response.getTotalAmount());
        assertTrue(response.getItems().isEmpty());
    }

    @Test
    @DisplayName("addToCart successfully adds a new product to the cart")
    void testAddToCart_NewProduct_Success() {
        when(userRepository.findByEmail("customer@example.com")).thenReturn(Optional.of(testUser));
        when(cartRepository.findByUserId(1L)).thenReturn(Optional.of(testCart));
        when(productRepository.findById(100L)).thenReturn(Optional.of(testProduct));
        when(inventoryRepository.findByProductId(100L)).thenReturn(Optional.of(testInventory));
        when(cartRepository.save(any(Cart.class))).thenReturn(testCart);

        AddToCartRequest request = new AddToCartRequest(100L, 2);
        CartResponse response = cartService.addToCart("customer@example.com", request);

        assertNotNull(response);
        assertEquals(1, response.getItems().size());
        assertEquals(2, response.getTotalItems());
        assertEquals(new BigDecimal("999.98"), response.getTotalAmount());
        assertEquals("Smartphone", response.getItems().get(0).getProductName());
        verify(cartItemRepository, times(1)).save(any(CartItem.class));
    }

    @Test
    @DisplayName("addToCart increments quantity for duplicate product in cart")
    void testAddToCart_DuplicateProduct_IncrementsQuantity() {
        CartItem existingItem = new CartItem(testCart, testProduct, 2);
        existingItem.setId(300L);
        testCart.addItem(existingItem);

        when(userRepository.findByEmail("customer@example.com")).thenReturn(Optional.of(testUser));
        when(cartRepository.findByUserId(1L)).thenReturn(Optional.of(testCart));
        when(productRepository.findById(100L)).thenReturn(Optional.of(testProduct));
        when(inventoryRepository.findByProductId(100L)).thenReturn(Optional.of(testInventory));
        when(cartRepository.save(any(Cart.class))).thenReturn(testCart);

        AddToCartRequest request = new AddToCartRequest(100L, 3);
        CartResponse response = cartService.addToCart("customer@example.com", request);

        assertNotNull(response);
        assertEquals(1, response.getItems().size());
        assertEquals(5, response.getTotalItems());
        assertEquals(5, existingItem.getQuantity());
        verify(cartItemRepository, times(1)).save(existingItem);
    }

    @Test
    @DisplayName("addToCart fails when requested quantity exceeds available stock")
    void testAddToCart_ExceedsStock_ThrowsException() {
        when(userRepository.findByEmail("customer@example.com")).thenReturn(Optional.of(testUser));
        when(cartRepository.findByUserId(1L)).thenReturn(Optional.of(testCart));
        when(productRepository.findById(100L)).thenReturn(Optional.of(testProduct));
        when(inventoryRepository.findByProductId(100L)).thenReturn(Optional.of(testInventory));

        AddToCartRequest request = new AddToCartRequest(100L, 15); // stock is 10

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> cartService.addToCart("customer@example.com", request)
        );

        assertTrue(exception.getMessage().contains("exceeds available stock"));
    }

    @Test
    @DisplayName("addToCart fails when product is inactive")
    void testAddToCart_InactiveProduct_ThrowsException() {
        testProduct.setActive(false);

        when(userRepository.findByEmail("customer@example.com")).thenReturn(Optional.of(testUser));
        when(cartRepository.findByUserId(1L)).thenReturn(Optional.of(testCart));
        when(productRepository.findById(100L)).thenReturn(Optional.of(testProduct));

        AddToCartRequest request = new AddToCartRequest(100L, 1);

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> cartService.addToCart("customer@example.com", request)
        );

        assertTrue(exception.getMessage().contains("inactive"));
    }

    @Test
    @DisplayName("updateCartItem successfully updates quantity")
    void testUpdateCartItem_Success() {
        CartItem item = new CartItem(testCart, testProduct, 2);
        item.setId(301L);
        testCart.addItem(item);

        when(userRepository.findByEmail("customer@example.com")).thenReturn(Optional.of(testUser));
        when(cartRepository.findByUserId(1L)).thenReturn(Optional.of(testCart));
        when(cartItemRepository.findById(301L)).thenReturn(Optional.of(item));
        when(inventoryRepository.findByProductId(100L)).thenReturn(Optional.of(testInventory));

        UpdateCartItemRequest request = new UpdateCartItemRequest(4);
        CartResponse response = cartService.updateCartItem("customer@example.com", 301L, request);

        assertNotNull(response);
        assertEquals(4, response.getTotalItems());
        assertEquals(4, item.getQuantity());
        verify(cartItemRepository, times(1)).save(item);
    }

    @Test
    @DisplayName("updateCartItem prevents user from modifying another user's cart item")
    void testUpdateCartItem_ForeignUser_AccessDenied() {
        Cart foreignCart = new Cart(otherUser);
        foreignCart.setId(999L);
        CartItem foreignItem = new CartItem(foreignCart, testProduct, 2);
        foreignItem.setId(302L);

        when(userRepository.findByEmail("customer@example.com")).thenReturn(Optional.of(testUser));
        when(cartRepository.findByUserId(1L)).thenReturn(Optional.of(testCart));
        when(cartItemRepository.findById(302L)).thenReturn(Optional.of(foreignItem));

        UpdateCartItemRequest request = new UpdateCartItemRequest(5);

        IllegalArgumentException exception = assertThrows(
                IllegalArgumentException.class,
                () -> cartService.updateCartItem("customer@example.com", 302L, request)
        );

        assertTrue(exception.getMessage().contains("Access denied"));
        verify(cartItemRepository, never()).save(any());
    }

    @Test
    @DisplayName("removeCartItem successfully removes item from cart")
    void testRemoveCartItem_Success() {
        CartItem item = new CartItem(testCart, testProduct, 2);
        item.setId(303L);
        testCart.addItem(item);

        when(userRepository.findByEmail("customer@example.com")).thenReturn(Optional.of(testUser));
        when(cartRepository.findByUserId(1L)).thenReturn(Optional.of(testCart));
        when(cartItemRepository.findById(303L)).thenReturn(Optional.of(item));

        CartResponse response = cartService.removeCartItem("customer@example.com", 303L);

        assertNotNull(response);
        assertEquals(0, response.getTotalItems());
        assertTrue(response.getItems().isEmpty());
        verify(cartItemRepository, times(1)).delete(item);
    }

    @Test
    @DisplayName("clearCart removes all items from the cart")
    void testClearCart_Success() {
        CartItem item1 = new CartItem(testCart, testProduct, 2);
        testCart.addItem(item1);

        when(userRepository.findByEmail("customer@example.com")).thenReturn(Optional.of(testUser));
        when(cartRepository.findByUserId(1L)).thenReturn(Optional.of(testCart));
        when(cartRepository.save(any(Cart.class))).thenReturn(testCart);

        CartResponse response = cartService.clearCart("customer@example.com");

        assertNotNull(response);
        assertEquals(0, response.getTotalItems());
        assertTrue(response.getItems().isEmpty());
    }
}
