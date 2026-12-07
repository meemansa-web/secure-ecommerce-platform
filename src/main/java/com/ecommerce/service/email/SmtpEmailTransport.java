package com.ecommerce.service.email;

import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

/**
 * Default SMTP transport backed by Spring's JavaMailSender.
 * Selected when app.mail.provider=smtp (default for local development).
 * When app.mail.provider=brevo, BrevoEmailTransport handles delivery over HTTPS (port 443).
 */
@Component
@ConditionalOnProperty(name = "app.mail.provider", havingValue = "smtp", matchIfMissing = true)
public class SmtpEmailTransport implements EmailTransport {

    private final JavaMailSender mailSender;

    @Value("${spring.mail.username:}")
    private String mailUsername;

    public SmtpEmailTransport(@Autowired(required = false) JavaMailSender mailSender) {
        this.mailSender = mailSender;
    }

    @Override
    public boolean isConfigured() {
        return mailSender != null && mailUsername != null && !mailUsername.trim().isEmpty();
    }

    @Override
    public void send(EmailMessage emailMessage) {
        if (!isConfigured()) {
            throw new IllegalStateException("Email service is temporarily unavailable. Please contact support.");
        }

        try {
            MimeMessage mimeMessage = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(mimeMessage, true, "UTF-8");

            String fromAddress = (mailUsername != null && !mailUsername.trim().isEmpty())
                    ? mailUsername.trim()
                    : emailMessage.fromEmail();
            helper.setFrom(new InternetAddress(fromAddress, emailMessage.fromName()));
            helper.setTo(emailMessage.to());
            helper.setSubject(emailMessage.subject());
            helper.setText(emailMessage.htmlBody(), true);

            mailSender.send(mimeMessage);
        } catch (Exception e) {
            throw new IllegalStateException("SMTP email delivery failed (" + e.getClass().getSimpleName() + ")", e);
        }
    }
}
