package com.ecommerce.service.email;

/**
 * Abstraction for transactional email delivery (SMTP for local dev, or HTTP email API in cloud Phase 2).
 */
public interface EmailTransport {

    boolean isConfigured();

    void send(EmailMessage message);
}
