package com.ecommerce.service.email;

import com.ecommerce.config.ProductionConfigValidator;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.concurrent.Flow;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class BrevoEmailTransportTest {

    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    @DisplayName("BrevoEmailTransport sends compliant v3 HTTPS payload and api-key header")
    @SuppressWarnings("unchecked")
    void testSendFormatsValidBrevoV3Request() throws Exception {
        HttpClient httpClient = mock(HttpClient.class);
        HttpResponse<String> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(201);
        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(response);

        BrevoEmailTransport transport = new BrevoEmailTransport(
                httpClient,
                "xkeysib-test-secret-value",
                "https://api.brevo.com/v3/smtp/email",
                "noreply@nivora.example",
                "Nivora",
                Duration.ofSeconds(10)
        );

        assertTrue(transport.isConfigured());

        transport.send(new EmailMessage(
                "customer@nivora.example",
                "noreply@nivora.example",
                "Nivora Security",
                "Your Nivora Sign-In Verification Code",
                "<p>OTP Code: 123456</p>"
        ));

        ArgumentCaptor<HttpRequest> requestCaptor = ArgumentCaptor.forClass(HttpRequest.class);
        verify(httpClient, times(1)).send(requestCaptor.capture(), any(HttpResponse.BodyHandler.class));

        HttpRequest captured = requestCaptor.getValue();
        assertEquals("POST", captured.method());
        assertEquals("https://api.brevo.com/v3/smtp/email", captured.uri().toString());
        assertEquals("xkeysib-test-secret-value", captured.headers().firstValue("api-key").orElse(null));
        assertEquals("application/json", captured.headers().firstValue("content-type").orElse(null));
        assertEquals("application/json", captured.headers().firstValue("accept").orElse(null));
        assertEquals(Duration.ofSeconds(10), captured.timeout().orElse(null));

        String rawBody = readRequestBody(captured);
        JsonNode root = jsonMapper.readTree(rawBody);
        assertEquals("Nivora Security", root.path("sender").path("name").asString());
        assertEquals("noreply@nivora.example", root.path("sender").path("email").asString());
        assertEquals(1, root.path("to").size());
        assertEquals("customer@nivora.example", root.path("to").get(0).path("email").asString());
        assertEquals("Your Nivora Sign-In Verification Code", root.path("subject").asString());
        assertEquals("<p>OTP Code: 123456</p>", root.path("htmlContent").asString());
    }

    @Test
    @DisplayName("BrevoEmailTransport masks API key and throws cleanly on non-2xx and I/O errors")
    @SuppressWarnings("unchecked")
    void testSendErrorHandlingWithoutSecretLeakage() throws Exception {
        String apiKey = "xkeysib-sensitive-key-should-never-leak";
        HttpClient httpClient = mock(HttpClient.class);
        HttpResponse<String> errorResponse = mock(HttpResponse.class);
        when(errorResponse.statusCode()).thenReturn(401);
        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(errorResponse);

        BrevoEmailTransport transport = new BrevoEmailTransport(
                httpClient,
                apiKey,
                "https://api.brevo.com/v3/smtp/email",
                "noreply@nivora.example",
                "Nivora",
                Duration.ofSeconds(10)
        );

        IllegalStateException statusEx = assertThrows(
                IllegalStateException.class,
                () -> transport.send(new EmailMessage("user@nivora.example", "", "", "Subject", "<p>Body</p>"))
        );
        assertTrue(statusEx.getMessage().contains("401"));
        assertFalse(statusEx.getMessage().contains(apiKey));

        when(httpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenThrow(new IOException("Connection reset for " + apiKey));

        IllegalStateException ioEx = assertThrows(
                IllegalStateException.class,
                () -> transport.send(new EmailMessage("user@nivora.example", "", "", "Subject", "<p>Body</p>"))
        );
        assertFalse(ioEx.getMessage().contains(apiKey));
    }

    @Test
    @DisplayName("BrevoEmailTransport configuration check rejects blanks, placeholders, and insecure external URLs")
    void testIsConfiguredValidation() {
        HttpClient client = mock(HttpClient.class);

        assertFalse(new BrevoEmailTransport(client, "", "https://api.brevo.com/v3/smtp/email", "noreply@nivora.example", "Nivora", Duration.ofSeconds(5)).isConfigured());
        assertFalse(new BrevoEmailTransport(client, "replace_with_brevo_key", "https://api.brevo.com/v3/smtp/email", "noreply@nivora.example", "Nivora", Duration.ofSeconds(5)).isConfigured());
        assertFalse(new BrevoEmailTransport(client, "your-brevo-key", "https://api.brevo.com/v3/smtp/email", "noreply@nivora.example", "Nivora", Duration.ofSeconds(5)).isConfigured());
        assertFalse(new BrevoEmailTransport(client, "xkeysib-valid", "https://api.brevo.com/v3/smtp/email", "", "Nivora", Duration.ofSeconds(5)).isConfigured());
        assertFalse(new BrevoEmailTransport(client, "xkeysib-valid", "http://api.brevo.com/v3/smtp/email", "noreply@nivora.example", "Nivora", Duration.ofSeconds(5)).isConfigured());

        assertTrue(new BrevoEmailTransport(client, "xkeysib-valid", "https://api.brevo.com/v3/smtp/email", "noreply@nivora.example", "Nivora", Duration.ofSeconds(5)).isConfigured());
    }

    @Test
    @DisplayName("Conditional transport wiring switches between SMTP default and Brevo HTTPS")
    void testConditionalBeanSelection() {
        ApplicationContextRunner baseRunner = new ApplicationContextRunner()
                .withBean(SmtpEmailTransport.class)
                .withBean(BrevoEmailTransport.class);

        baseRunner.run(ctx -> {
            assertEquals(1, ctx.getBeansOfType(EmailTransport.class).size());
            assertTrue(ctx.containsBean("smtpEmailTransport"));
            assertFalse(ctx.containsBean("brevoEmailTransport"));
        });

        baseRunner
                .withPropertyValues(
                        "app.mail.provider=brevo",
                        "app.mail.brevo.api-key=xkeysib-valid-key",
                        "app.mail.from=noreply@nivora.example"
                )
                .run(ctx -> {
                    assertEquals(1, ctx.getBeansOfType(EmailTransport.class).size());
                    assertFalse(ctx.containsBean("smtpEmailTransport"));
                    assertTrue(ctx.containsBean("brevoEmailTransport"));
                    assertTrue(ctx.getBean(EmailTransport.class).isConfigured());
                });
    }

    @Test
    @DisplayName("ProductionConfigValidator accepts Brevo without SMTP creds and rejects missing Brevo config")
    void testProductionConfigValidatorWithBrevoTransport() {
        HttpClient client = mock(HttpClient.class);

        BrevoEmailTransport validBrevo = new BrevoEmailTransport(
                client,
                "xkeysib-prod-valid",
                "https://api.brevo.com/v3/smtp/email",
                "noreply@nivora.example",
                "Nivora",
                Duration.ofSeconds(5)
        );
        ProductionConfigValidator validValidator = new ProductionConfigValidator(validBrevo);
        populateCommonProdFields(validValidator);
        ReflectionTestUtils.setField(validValidator, "mailUsername", "");
        ReflectionTestUtils.setField(validValidator, "mailPassword", "");
        assertDoesNotThrow(() -> ReflectionTestUtils.invokeMethod(validValidator, "validateMandatoryProductionConfig"));

        BrevoEmailTransport missingSenderBrevo = new BrevoEmailTransport(
                client,
                "xkeysib-prod-valid",
                "https://api.brevo.com/v3/smtp/email",
                "",
                "Nivora",
                Duration.ofSeconds(5)
        );
        ProductionConfigValidator failingValidator = new ProductionConfigValidator(missingSenderBrevo);
        populateCommonProdFields(failingValidator);
        ReflectionTestUtils.setField(failingValidator, "mailUsername", "");
        ReflectionTestUtils.setField(failingValidator, "mailPassword", "");
        IllegalStateException ex = assertThrows(
                IllegalStateException.class,
                () -> ReflectionTestUtils.invokeMethod(failingValidator, "validateMandatoryProductionConfig")
        );
        assertTrue(ex.getMessage().contains("BrevoEmailTransport"));
    }

    private static void populateCommonProdFields(ProductionConfigValidator validator) {
        ReflectionTestUtils.setField(validator, "dbUrl", "jdbc:mysql://prod-db:3306/nivora?sslMode=REQUIRED");
        ReflectionTestUtils.setField(validator, "dbUsername", "nivora_user");
        ReflectionTestUtils.setField(validator, "dbPassword", "super-secret-value-123");
        ReflectionTestUtils.setField(validator, "frontendUrl", "https://shop.nivora.example");
        ReflectionTestUtils.setField(validator, "appFrontendUrl", "https://shop.nivora.example");
    }

    private static String readRequestBody(HttpRequest request) {
        HttpRequest.BodyPublisher publisher = request.bodyPublisher().orElseThrow();
        StringBuilder sb = new StringBuilder();
        publisher.subscribe(new Flow.Subscriber<>() {
            @Override
            public void onSubscribe(Flow.Subscription subscription) {
                subscription.request(Long.MAX_VALUE);
            }

            @Override
            public void onNext(ByteBuffer item) {
                byte[] bytes = new byte[item.remaining()];
                item.get(bytes);
                sb.append(new String(bytes, java.nio.charset.StandardCharsets.UTF_8));
            }

            @Override
            public void onError(Throwable throwable) {
                throw new RuntimeException(throwable);
            }

            @Override
            public void onComplete() {
            }
        });
        return sb.toString();
    }
}
