package com.ecommerce.service.email;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * HTTPS transactional email transport backed by Brevo v3 SMTP API (/v3/smtp/email).
 * Activated when app.mail.provider=brevo for platforms like Render Free that block outbound SMTP ports.
 */
@Component
@ConditionalOnProperty(name = "app.mail.provider", havingValue = "brevo")
public class BrevoEmailTransport implements EmailTransport {

    private static final Logger logger = LoggerFactory.getLogger(BrevoEmailTransport.class);
    private static final String DEFAULT_ENDPOINT = "https://api.brevo.com/v3/smtp/email";

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final String apiKey;
    private final String endpoint;
    private final String defaultFromEmail;
    private final String defaultFromName;
    private final Duration readTimeout;

    @Autowired
    public BrevoEmailTransport(
            @Value("${app.mail.brevo.api-key:}") String apiKey,
            @Value("${app.mail.brevo.endpoint:" + DEFAULT_ENDPOINT + "}") String endpoint,
            @Value("${app.mail.from:${spring.mail.username:}}") String defaultFromEmail,
            @Value("${app.mail.from-name:Nivora}") String defaultFromName,
            @Value("${app.mail.brevo.connect-timeout-ms:5000}") long connectTimeoutMs,
            @Value("${app.mail.brevo.read-timeout-ms:10000}") long readTimeoutMs
    ) {
        this(
                HttpClient.newBuilder()
                        .connectTimeout(Duration.ofMillis(Math.max(1000L, connectTimeoutMs)))
                        .build(),
                apiKey,
                endpoint,
                defaultFromEmail,
                defaultFromName,
                Duration.ofMillis(Math.max(1000L, readTimeoutMs))
        );
    }

    BrevoEmailTransport(
            HttpClient httpClient,
            String apiKey,
            String endpoint,
            String defaultFromEmail,
            String defaultFromName,
            Duration readTimeout
    ) {
        this.httpClient = httpClient;
        this.objectMapper = JsonMapper.builder().build();
        this.apiKey = apiKey != null ? apiKey.trim() : "";
        this.endpoint = (endpoint == null || endpoint.isBlank()) ? DEFAULT_ENDPOINT : endpoint.trim();
        this.defaultFromEmail = defaultFromEmail != null ? defaultFromEmail.trim() : "";
        this.defaultFromName = (defaultFromName == null || defaultFromName.isBlank()) ? "Nivora" : defaultFromName.trim();
        this.readTimeout = readTimeout != null ? readTimeout : Duration.ofSeconds(10);
    }

    @Override
    public boolean isConfigured() {
        return !isBlankOrPlaceholder(apiKey)
                && !isBlankOrPlaceholder(defaultFromEmail)
                && isValidEndpoint(endpoint);
    }

    @Override
    public void send(EmailMessage message) {
        if (message == null) {
            throw new IllegalArgumentException("Email message cannot be null.");
        }
        if (isBlankOrPlaceholder(apiKey)) {
            throw new IllegalStateException("Brevo HTTPS email transport is not configured with a valid API key.");
        }
        if (!isValidEndpoint(endpoint)) {
            throw new IllegalStateException("Brevo HTTPS email endpoint configuration is invalid.");
        }

        String recipient = trimToEmpty(message.to());
        String senderEmail = firstNonBlank(trimToEmpty(message.fromEmail()), defaultFromEmail);
        String senderName = firstNonBlank(trimToEmpty(message.fromName()), defaultFromName, "Nivora");
        String subject = trimToEmpty(message.subject());
        String htmlBody = message.htmlBody() != null ? message.htmlBody() : "";

        if (recipient.isEmpty()) {
            throw new IllegalStateException("Email recipient address is required for Brevo delivery.");
        }
        if (isBlankOrPlaceholder(senderEmail)) {
            throw new IllegalStateException("Verified sender address (MAIL_FROM) is required for Brevo delivery.");
        }
        if (subject.isEmpty() || htmlBody.isBlank()) {
            throw new IllegalStateException("Email subject and HTML content are required for Brevo delivery.");
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("sender", Map.of("name", senderName, "email", senderEmail));
        payload.put("to", List.of(Map.of("email", recipient)));
        payload.put("subject", subject);
        payload.put("htmlContent", htmlBody);

        String requestBody;
        try {
            requestBody = objectMapper.writeValueAsString(payload);
        } catch (RuntimeException ex) {
            throw new IllegalStateException("Failed to serialize Brevo transactional email payload.", ex);
        }

        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(endpoint))
                .timeout(readTimeout)
                .header("accept", "application/json")
                .header("content-type", "application/json")
                .header("api-key", apiKey)
                .POST(HttpRequest.BodyPublishers.ofString(requestBody, StandardCharsets.UTF_8))
                .build();

        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            int statusCode = response.statusCode();
            if (statusCode < 200 || statusCode >= 300) {
                logger.error("[EMAIL BREVO ERROR] Brevo HTTPS dispatch failed with HTTP status {}", statusCode);
                throw new IllegalStateException("Brevo HTTPS email delivery failed with status " + statusCode);
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            logger.error("[EMAIL BREVO ERROR] Brevo HTTPS dispatch interrupted");
            throw new IllegalStateException("Brevo HTTPS email delivery interrupted.", ex);
        } catch (IOException ex) {
            logger.error("[EMAIL BREVO ERROR] Brevo HTTPS transport I/O failure ({})", ex.getClass().getSimpleName());
            throw new IllegalStateException("Brevo HTTPS email delivery failed due to network I/O error.", ex);
        }
    }

    private static boolean isBlankOrPlaceholder(String value) {
        if (value == null || value.isBlank()) {
            return true;
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        return normalized.contains("replace_with_")
                || normalized.contains("your_")
                || normalized.contains("your-")
                || normalized.equals("changeme");
    }

    private static boolean isValidEndpoint(String candidate) {
        if (candidate == null || candidate.isBlank()) {
            return false;
        }
        try {
            URI uri = URI.create(candidate.trim());
            String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase(Locale.ROOT) : "";
            String host = uri.getHost() != null ? uri.getHost().toLowerCase(Locale.ROOT) : "";
            if ("https".equals(scheme)) {
                return !host.isEmpty();
            }
            return "http".equals(scheme) && ("localhost".equals(host) || "127.0.0.1".equals(host));
        } catch (IllegalArgumentException ex) {
            return false;
        }
    }

    private static String trimToEmpty(String value) {
        return value != null ? value.trim() : "";
    }

    private static String firstNonBlank(String... candidates) {
        for (String candidate : candidates) {
            if (candidate != null && !candidate.isBlank()) {
                return candidate.trim();
            }
        }
        return "";
    }
}
