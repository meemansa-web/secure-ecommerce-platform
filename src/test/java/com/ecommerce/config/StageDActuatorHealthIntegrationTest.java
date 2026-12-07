package com.ecommerce.config;

import jakarta.servlet.Filter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
class StageDActuatorHealthIntegrationTest {

    @Autowired
    private WebApplicationContext webApplicationContext;

    @Autowired
    @Qualifier("springSecurityFilterChain")
    private Filter springSecurityFilterChain;

    private MockMvc mockMvc;

    @BeforeEach
    void setup() {
        this.mockMvc = MockMvcBuilders
                .webAppContextSetup(webApplicationContext)
                .addFilters(springSecurityFilterChain)
                .build();
    }

    @Test
    @DisplayName("Public health probes return UP without exposing DB URLs, details, or credentials")
    void testHealthProbesUpAndSanitized() throws Exception {
        String[] endpoints = {
                "/actuator/health",
                "/actuator/health/liveness",
                "/actuator/health/readiness"
        };

        for (String endpoint : endpoints) {
            mockMvc.perform(get(endpoint))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("UP"))
                    .andExpect(jsonPath("$.components").doesNotExist())
                    .andExpect(jsonPath("$.details").doesNotExist())
                    .andExpect(content().string(not(containsString("jdbc:mysql"))))
                    .andExpect(content().string(not(containsString("secure_ecommerce"))));
        }
    }

    @Test
    @DisplayName("Sensitive actuator endpoints are blocked from unauthenticated access")
    void testSensitiveActuatorEndpointsBlocked() throws Exception {
        String[] sensitiveEndpoints = {
                "/actuator/env",
                "/actuator/beans",
                "/actuator/configprops",
                "/actuator/mappings"
        };

        for (String endpoint : sensitiveEndpoints) {
            mockMvc.perform(get(endpoint))
                    .andExpect(status().isUnauthorized());
        }
    }
}
