package com.ecommerce.service.email;

/**
 * Provider-independent email payload used by EmailTransport implementations.
 */
public record EmailMessage(
        String to,
        String fromEmail,
        String fromName,
        String subject,
        String htmlBody
) {
}
