package com.ecommerce.config;

import com.ecommerce.security.CustomAuthenticationEntryPoint;
import com.ecommerce.security.CustomerUserDetailService;
import com.ecommerce.security.JwtAuthenticationFilter;
import com.ecommerce.security.JwtService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.DefaultCorsProcessor;

import java.util.Base64;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;

class CorsAndConfigValidationTest {

    private SecurityConfig createSecurityConfig(String allowedOrigins) {
        JwtService jwtService = mock(JwtService.class);
        CustomerUserDetailService userDetailService = mock(CustomerUserDetailService.class);
        JwtAuthenticationFilter jwtFilter = new JwtAuthenticationFilter(jwtService, userDetailService);
        CustomAuthenticationEntryPoint entryPoint = new CustomAuthenticationEntryPoint();
        return new SecurityConfig(jwtFilter, entryPoint, allowedOrigins);
    }

    @Test
    @DisplayName("CORS allows configured explicit origin and preflight OPTIONS request")
    void testCorsAllowsConfiguredOriginAndPreflight() throws Exception {
        SecurityConfig config = createSecurityConfig("https://app.nivora.example, http://localhost:5173");
        CorsConfigurationSource source = config.corsConfigurationSource();
        DefaultCorsProcessor processor = new DefaultCorsProcessor();

        MockHttpServletRequest preflightReq = new MockHttpServletRequest("OPTIONS", "/api/products");
        preflightReq.addHeader("Origin", "https://app.nivora.example");
        preflightReq.addHeader("Access-Control-Request-Method", "GET");
        preflightReq.addHeader("Access-Control-Request-Headers", "Authorization, Content-Type");

        MockHttpServletResponse preflightResp = new MockHttpServletResponse();
        CorsConfiguration corsConfig = source.getCorsConfiguration(preflightReq);
        assertNotNull(corsConfig);

        boolean accepted = processor.processRequest(corsConfig, preflightReq, preflightResp);
        assertTrue(accepted);
        assertEquals("https://app.nivora.example", preflightResp.getHeader("Access-Control-Allow-Origin"));
        assertEquals("true", preflightResp.getHeader("Access-Control-Allow-Credentials"));
    }

    @Test
    @DisplayName("CORS rejects disallowed origin")
    void testCorsRejectsDisallowedOrigin() throws Exception {
        SecurityConfig config = createSecurityConfig("https://app.nivora.example");
        CorsConfigurationSource source = config.corsConfigurationSource();
        DefaultCorsProcessor processor = new DefaultCorsProcessor();

        MockHttpServletRequest req = new MockHttpServletRequest("GET", "/api/products");
        req.addHeader("Origin", "https://evil.example.com");

        MockHttpServletResponse resp = new MockHttpServletResponse();
        CorsConfiguration corsConfig = source.getCorsConfiguration(req);
        assertNotNull(corsConfig);

        boolean accepted = processor.processRequest(corsConfig, req, resp);
        assertFalse(accepted);
        assertNull(resp.getHeader("Access-Control-Allow-Origin"));
    }

    @Test
    @DisplayName("CORS configuration rejects wildcard origin when credentials are enabled")
    void testCorsRejectsWildcardOrigin() {
        assertThrows(IllegalStateException.class, () -> createSecurityConfig("*"));
        assertThrows(IllegalStateException.class, () -> createSecurityConfig("https://*.nivora.example"));
    }

    @Test
    @DisplayName("CORS configuration rejects blank origins")
    void testCorsRejectsBlankOrigin() {
        assertThrows(IllegalStateException.class, () -> createSecurityConfig("   "));
    }

    @Test
    @DisplayName("JwtService fails fast on missing, non-Base64, or weak secrets")
    void testJwtServiceValidation() {
        JwtService blankJwt = new JwtService();
        ReflectionTestUtils.setField(blankJwt, "secretKey", "  ");
        ReflectionTestUtils.setField(blankJwt, "jwtExpiration", 3600000L);
        assertThrows(IllegalStateException.class, () -> ReflectionTestUtils.invokeMethod(blankJwt, "validateConfiguration"));

        JwtService shortJwt = new JwtService();
        String shortSecret = Base64.getEncoder().encodeToString("too-short".getBytes());
        ReflectionTestUtils.setField(shortJwt, "secretKey", shortSecret);
        ReflectionTestUtils.setField(shortJwt, "jwtExpiration", 3600000L);
        assertThrows(IllegalStateException.class, () -> ReflectionTestUtils.invokeMethod(shortJwt, "validateConfiguration"));

        JwtService validJwt = new JwtService();
        String validSecret = Base64.getEncoder().encodeToString(new byte[32]);
        ReflectionTestUtils.setField(validJwt, "secretKey", validSecret);
        ReflectionTestUtils.setField(validJwt, "jwtExpiration", 3600000L);
        assertDoesNotThrow(() -> ReflectionTestUtils.invokeMethod(validJwt, "validateConfiguration"));
    }
}
