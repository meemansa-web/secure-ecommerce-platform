package com.ecommerce.security;

import com.ecommerce.config.ProductionConfigValidator;
import com.ecommerce.dto.response.ErrorResponse;
import com.ecommerce.exception.GlobalExceptionHandler;
import com.ecommerce.exception.ServiceUnavailableException;
import com.ecommerce.exception.TooManyRequestsException;
import com.ecommerce.exception.UserNotFoundException;
import com.ecommerce.service.email.EmailMessage;
import com.ecommerce.service.email.EmailTransport;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

class StageDRuntimeSecurityAndExceptionTest {

    @Test
    @DisplayName("ProductionConfigValidator fails clearly without exposing secret values")
    void testProductionConfigValidatorFailsFastWithoutSecretLeak() {
        ProductionConfigValidator validator = new ProductionConfigValidator();
        ReflectionTestUtils.setField(validator, "dbUrl", "jdbc:mysql://prod-db:3306/nivora?useSSL=true");
        ReflectionTestUtils.setField(validator, "dbUsername", "nivora_user");
        ReflectionTestUtils.setField(validator, "dbPassword", "super-secret-value-123");
        ReflectionTestUtils.setField(validator, "frontendUrl", "https://shop.nivora.example");
        ReflectionTestUtils.setField(validator, "appFrontendUrl", "https://shop.nivora.example");
        ReflectionTestUtils.setField(validator, "mailUsername", "mailer@nivora.example");
        ReflectionTestUtils.setField(validator, "mailPassword", "  ");

        IllegalStateException ex = assertThrows(
                IllegalStateException.class,
                () -> ReflectionTestUtils.invokeMethod(validator, "validateMandatoryProductionConfig")
        );
        assertTrue(ex.getMessage().contains("MAIL_PASSWORD"));
        assertFalse(ex.getMessage().contains("super-secret-value-123"));

        // Placeholder rejection
        ReflectionTestUtils.setField(validator, "mailPassword", "replace_with_mail_password");
        assertThrows(
                IllegalStateException.class,
                () -> ReflectionTestUtils.invokeMethod(validator, "validateMandatoryProductionConfig")
        );

        // Valid config passes
        ReflectionTestUtils.setField(validator, "mailPassword", "real-configured-smtp-secret");
        assertDoesNotThrow(() -> ReflectionTestUtils.invokeMethod(validator, "validateMandatoryProductionConfig"));
    }

    @Test
    @DisplayName("ProductionConfigValidator allows future non-SMTP EmailTransport without SMTP credentials")
    void testProductionConfigValidatorWithCustomHttpTransport() {
        EmailTransport customHttpTransport = new EmailTransport() {
            @Override
            public boolean isConfigured() {
                return true;
            }

            @Override
            public void send(EmailMessage message) {
            }
        };

        ProductionConfigValidator validator = new ProductionConfigValidator(customHttpTransport);
        ReflectionTestUtils.setField(validator, "dbUrl", "jdbc:mysql://prod-db:3306/nivora?useSSL=true");
        ReflectionTestUtils.setField(validator, "dbUsername", "nivora_user");
        ReflectionTestUtils.setField(validator, "dbPassword", "super-secret-value-123");
        ReflectionTestUtils.setField(validator, "frontendUrl", "https://shop.nivora.example");
        ReflectionTestUtils.setField(validator, "appFrontendUrl", "https://shop.nivora.example");
        ReflectionTestUtils.setField(validator, "mailUsername", "");
        ReflectionTestUtils.setField(validator, "mailPassword", "");

        assertDoesNotThrow(() -> ReflectionTestUtils.invokeMethod(validator, "validateMandatoryProductionConfig"));

        EmailTransport unconfiguredCustom = new EmailTransport() {
            @Override
            public boolean isConfigured() {
                return false;
            }

            @Override
            public void send(EmailMessage message) {
            }
        };
        ProductionConfigValidator failingValidator = new ProductionConfigValidator(unconfiguredCustom);
        ReflectionTestUtils.setField(failingValidator, "dbUrl", "jdbc:mysql://prod-db:3306/nivora?useSSL=true");
        ReflectionTestUtils.setField(failingValidator, "dbUsername", "nivora_user");
        ReflectionTestUtils.setField(failingValidator, "dbPassword", "super-secret-value-123");
        ReflectionTestUtils.setField(failingValidator, "frontendUrl", "https://shop.nivora.example");
        ReflectionTestUtils.setField(failingValidator, "appFrontendUrl", "https://shop.nivora.example");
        assertThrows(
                IllegalStateException.class,
                () -> ReflectionTestUtils.invokeMethod(failingValidator, "validateMandatoryProductionConfig")
        );
    }

    @Test
    @DisplayName("AuthRateLimitFilter ignores spoofed X-Forwarded-For headers and bounds tracked state")
    void testAuthRateLimitFilterBlocksBurstRequests() throws Exception {
        AuthRateLimitFilter filter = new AuthRateLimitFilter(2, 16);
        FilterChain chain = mock(FilterChain.class);

        for (int i = 0; i < 2; i++) {
            MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/auth/login");
            req.setRemoteAddr("198.51.100.10");
            req.addHeader("X-Forwarded-For", "203.0.113." + (i + 1));
            MockHttpServletResponse res = new MockHttpServletResponse();
            filter.doFilter(req, res, chain);
            assertEquals(200, res.getStatus());
        }

        // Spoofing a new X-Forwarded-For header on the same remoteAddr must still be blocked
        MockHttpServletRequest blockedReq = new MockHttpServletRequest("POST", "/api/auth/login");
        blockedReq.setRemoteAddr("198.51.100.10");
        blockedReq.addHeader("X-Forwarded-For", "192.0.2.99");
        MockHttpServletResponse blockedRes = new MockHttpServletResponse();
        filter.doFilter(blockedReq, blockedRes, chain);

        assertEquals(429, blockedRes.getStatus());
        assertNotNull(blockedRes.getHeader("Retry-After"));
        assertTrue(blockedRes.getContentAsString().contains("Too Many Requests"));
        verify(chain, times(2)).doFilter(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());

        // High-cardinality IP burst must remain bounded by maxTrackedKeys
        for (int i = 0; i < 40; i++) {
            MockHttpServletRequest floodReq = new MockHttpServletRequest("POST", "/api/auth/login");
            floodReq.setRemoteAddr("10.0.0." + i);
            filter.doFilter(floodReq, new MockHttpServletResponse(), chain);
        }
        assertTrue(filter.getTrackedKeyCount() <= 16);
    }

    @Test
    @DisplayName("GlobalExceptionHandler returns consistent sanitized JSON across HTTP 400..503 without SQL/stack leaks")
    void testGlobalExceptionHandlerSanitizedResponses() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler();
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/api/test");

        ResponseEntity<ErrorResponse> r400 = handler.handleIllegalArgument(new IllegalArgumentException("Invalid input field"), request);
        assertEquals(HttpStatus.BAD_REQUEST, r400.getStatusCode());

        ResponseEntity<ErrorResponse> r401 = handler.handleBadCredentials(new BadCredentialsException("bad"), request);
        assertEquals(HttpStatus.UNAUTHORIZED, r401.getStatusCode());

        ResponseEntity<ErrorResponse> r403 = handler.handleAccessDenied(new AccessDeniedException("denied"), request);
        assertEquals(HttpStatus.FORBIDDEN, r403.getStatusCode());

        ResponseEntity<ErrorResponse> r404 = handler.handleDomainNotFound(new UserNotFoundException("Not found"), request);
        assertEquals(HttpStatus.NOT_FOUND, r404.getStatusCode());

        ResponseEntity<ErrorResponse> r409 = handler.handleDataIntegrityViolation(
                new DataIntegrityViolationException("Duplicate entry 'x' for SQL constraint UK_123"), request
        );
        assertEquals(HttpStatus.CONFLICT, r409.getStatusCode());
        assertFalse(r409.getBody().getMessage().contains("UK_123"));

        ResponseEntity<ErrorResponse> r429 = handler.handleTooManyRequests(new TooManyRequestsException("Wait 30s"), request);
        assertEquals(HttpStatus.TOO_MANY_REQUESTS, r429.getStatusCode());

        ResponseEntity<ErrorResponse> r503a = handler.handleServiceUnavailable(
                new ServiceUnavailableException("Mail down"), request
        );
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, r503a.getStatusCode());

        ResponseEntity<ErrorResponse> r503b = handler.handleDatabaseUnavailable(
                new DataAccessResourceFailureException("JDBC connect error password=secret"), request
        );
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, r503b.getStatusCode());
        assertFalse(r503b.getBody().getMessage().contains("password=secret"));

        ResponseEntity<ErrorResponse> r500 = handler.handleGeneralException(
                new RuntimeException("SELECT * FROM users WHERE password='raw'"), request
        );
        assertEquals(HttpStatus.INTERNAL_SERVER_ERROR, r500.getStatusCode());
        assertFalse(r500.getBody().getMessage().contains("SELECT * FROM"));
        assertEquals("An unexpected internal error occurred. Please try again later.", r500.getBody().getMessage());
    }
}
