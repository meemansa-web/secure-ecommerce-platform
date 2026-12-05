package com.ecommerce.service;

import com.ecommerce.dto.request.AddToCartRequest;
import com.ecommerce.dto.request.UpdateCartItemRequest;
import com.ecommerce.dto.response.CartResponse;

public interface CartService {

    CartResponse getCart(String userEmail);

    CartResponse addToCart(String userEmail, AddToCartRequest request);

    CartResponse updateCartItem(String userEmail, Long itemId, UpdateCartItemRequest request);

    CartResponse removeCartItem(String userEmail, Long itemId);

    CartResponse clearCart(String userEmail);
}
