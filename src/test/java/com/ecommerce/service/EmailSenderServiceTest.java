package com.ecommerce.service;

import com.ecommerce.entity.Order;
import com.ecommerce.entity.OrderItem;
import com.ecommerce.entity.User;
import com.ecommerce.service.email.EmailMessage;
import com.ecommerce.service.email.EmailTransport;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class EmailSenderServiceTest {

    @Test
    @DisplayName("Welcome and order confirmation emails use configured frontend URL and escape HTML input")
    void testConfiguredFrontendUrlAndHtmlEscaping() {
        EmailTransport transport = mock(EmailTransport.class);
        when(transport.isConfigured()).thenReturn(true);

        EmailSenderServiceImpl service = new EmailSenderServiceImpl(transport);
        ReflectionTestUtils.setField(service, "defaultFromEmail", "noreply@nivora.example");
        ReflectionTestUtils.setField(service, "defaultFromName", "Nivora");
        ReflectionTestUtils.setField(service, "frontendUrlRaw", "https://shop.nivora.example/, https://www.nivora.example");

        service.sendWelcomeEmail("user@example.com", "<script>alert(1)</script>", "CUSTOMER");

        ArgumentCaptor<EmailMessage> msgCaptor = ArgumentCaptor.forClass(EmailMessage.class);
        verify(transport).send(msgCaptor.capture());
        String welcomeHtml = msgCaptor.getValue().htmlBody();
        assertTrue(welcomeHtml.contains("https://shop.nivora.example/login"));
        assertFalse(welcomeHtml.contains("localhost:5173"));
        assertFalse(welcomeHtml.contains("<script>"));
        assertTrue(welcomeHtml.contains("&lt;script&gt;"));

        User user = new User();
        user.setEmail("buyer@example.com");
        user.setFirstname("Buyer");

        Order order = new Order();
        order.setUser(user);
        order.setOrderNumber("ORD-123");
        order.setTotalAmount(new BigDecimal("499.00"));
        order.setShippingAddress("<b>123 Main St</b>");
        OrderItem item = new OrderItem();
        item.setProductName("Silk <i>Scarf</i>");
        item.setQuantity(1);
        item.setPrice(new BigDecimal("499.00"));
        item.setSubtotal(new BigDecimal("499.00"));
        order.setItems(List.of(item));

        service.sendOrderConfirmationEmail(order);
        verify(transport, times(2)).send(msgCaptor.capture());
        String orderHtml = msgCaptor.getValue().htmlBody();
        assertTrue(orderHtml.contains("https://shop.nivora.example/customer/orders"));
        assertFalse(orderHtml.contains("localhost:5173"));
        assertFalse(orderHtml.contains("<b>123 Main St</b>"));
        assertTrue(orderHtml.contains("&lt;b&gt;123 Main St&lt;/b&gt;"));
    }

    @Test
    @DisplayName("OTP email throws when transport is unconfigured or fails; non-critical emails fail gracefully")
    void testEmailFailureHandling() {
        EmailTransport transport = mock(EmailTransport.class);
        when(transport.isConfigured()).thenReturn(false);

        EmailSenderServiceImpl service = new EmailSenderServiceImpl(transport);
        ReflectionTestUtils.setField(service, "defaultFromEmail", "noreply@nivora.example");
        ReflectionTestUtils.setField(service, "defaultFromName", "Nivora");
        ReflectionTestUtils.setField(service, "frontendUrlRaw", "https://shop.nivora.example");

        assertThrows(IllegalStateException.class, () -> service.sendOtpEmail("user@example.com", "123456"));

        // Welcome email skips gracefully when unconfigured
        assertDoesNotThrow(() -> service.sendWelcomeEmail("user@example.com", "user", "CUSTOMER"));
        verify(transport, never()).send(any());
    }
}
