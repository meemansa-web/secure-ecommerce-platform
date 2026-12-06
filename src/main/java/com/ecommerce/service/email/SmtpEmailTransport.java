package com.ecommerce.service.email;

import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Component;

/**
 * Default SMTP transport backed by Spring's JavaMailSender.
 * Note: Some cloud platforms restrict outbound SMTP ports (25/465/587);
 * an HTTP-based EmailTransport bean can replace this in Phase 2 without changing callers.
 */
@Component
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
