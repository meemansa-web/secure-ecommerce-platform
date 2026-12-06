package com.ecommerce.config;

import com.ecommerce.service.email.EmailTransport;
import com.ecommerce.service.email.SmtpEmailTransport;
import jakarta.annotation.PostConstruct;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Fails fast on startup under the 'prod' profile when mandatory production configuration is missing
 * or still contains unreplaced example placeholders, without logging any secret values.
 * Checks SMTP credentials only when SmtpEmailTransport is active so a future HTTP email transport
 * implementation can be swapped in without requiring irrelevant SMTP properties.
 */
@Component
@Profile("prod")
public class ProductionConfigValidator {

    private static final List<String> PLACEHOLDER_PREFIXES = List.of(
            "replace_with_",
            "your_database_",
            "your_base64_",
            "your_email_"
    );

    private final EmailTransport emailTransport;

    @Value("${spring.datasource.url:}")
    private String dbUrl;

    @Value("${spring.datasource.username:}")
    private String dbUsername;

    @Value("${spring.datasource.password:}")
    private String dbPassword;

    @Value("${app.cors.allowed-origins:}")
    private String frontendUrl;

    @Value("${app.frontend.url:}")
    private String appFrontendUrl;

    @Value("${spring.mail.username:}")
    private String mailUsername;

    @Value("${spring.mail.password:}")
    private String mailPassword;

    public ProductionConfigValidator() {
        this(null);
    }

    @Autowired
    public ProductionConfigValidator(@Autowired(required = false) EmailTransport emailTransport) {
        this.emailTransport = emailTransport;
    }

    @PostConstruct
    void validateMandatoryProductionConfig() {
        requireNonBlank("DB_URL (spring.datasource.url)", dbUrl);
        if (!dbUrl.trim().startsWith("jdbc:mysql:")) {
            throw new IllegalStateException("Production DB_URL must be a valid jdbc:mysql: connection string.");
        }
        requireNonBlank("DB_USERNAME (spring.datasource.username)", dbUsername);
        requireNonBlank("DB_PASSWORD (spring.datasource.password)", dbPassword);
        requireNonBlank("FRONTEND_URL (app.cors.allowed-origins)", frontendUrl);
        requireNonBlank("APP_FRONTEND_URL (app.frontend.url)", appFrontendUrl);

        if (emailTransport == null || emailTransport instanceof SmtpEmailTransport) {
            requireNonBlank("MAIL_USERNAME (spring.mail.username)", mailUsername);
            requireNonBlank("MAIL_PASSWORD (spring.mail.password)", mailPassword);
        } else if (!emailTransport.isConfigured()) {
            throw new IllegalStateException(
                    "Configured EmailTransport (" + emailTransport.getClass().getSimpleName()
                            + ") is missing required production configuration."
            );
        }
    }

    private static void requireNonBlank(String propertyLabel, String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException("Mandatory production configuration missing: " + propertyLabel);
        }
        String trimmedLower = value.trim().toLowerCase();
        for (String prefix : PLACEHOLDER_PREFIXES) {
            if (trimmedLower.startsWith(prefix)) {
                throw new IllegalStateException("Mandatory production configuration still uses placeholder: " + propertyLabel);
            }
        }
    }
}
