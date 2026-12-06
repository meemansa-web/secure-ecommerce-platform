package com.ecommerce.service;

import com.ecommerce.dto.request.ChangePasswordRequest;
import com.ecommerce.dto.response.MessageResponse;

public interface CustomerService {

    MessageResponse changePassword(String email, ChangePasswordRequest request);
}
