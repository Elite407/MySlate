package com.olp.service;

import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

/**
 * Service for sending real email notifications (OTPs, payment receipts, refund credit notes).
 * Owned by Shubh (Notification & Receipts Engine).
 */
@Service
public class EmailService {
    @org.springframework.beans.factory.annotation.Autowired(required=false) private BrevoEmailClient brevoEmailClient;

    private static final Logger log = LoggerFactory.getLogger(EmailService.class);

    private final JavaMailSender mailSender;

    @Value("${spring.mail.username:}")
    private String senderEmail;

    @Value("${app.mail.from-address:${MAIL_FROM_ADDRESS:}}")
    private String fromAddress;

    private String senderAddress() {
        return fromAddress != null && !fromAddress.isBlank() ? fromAddress.trim() : senderEmail;
    }

    @Value("${app.mail.fail-on-unconfigured:false}")
    private boolean failOnUnconfigured = false;

    public EmailService(@org.springframework.lang.Nullable JavaMailSender mailSender) {
        this.mailSender = mailSender;
    }

    public boolean isSmtpConfigured() {
        return mailSender != null && senderEmail != null && !senderEmail.isBlank();
    }

    private boolean usesHttps() {
        return brevoEmailClient != null && brevoEmailClient.isConfigured();
    }

    /** True when either the HTTPS provider or SMTP is set up. */
    public boolean canDeliver() {
        return usesHttps() || isSmtpConfigured();
    }

    private MimeMessage newMessage() {
        return usesHttps() ? new MimeMessage((jakarta.mail.Session) null) : mailSender.createMimeMessage();
    }

    /** Render's free plan blocks SMTP ports, so every message goes over HTTPS whenever Brevo is configured. */
    private void deliver(MimeMessage message) {
        if (usesHttps()) {
            brevoEmailClient.sendMime(message);
        } else {
            mailSender.send(message);
        }
    }

    public void setSenderEmail(String senderEmail) {
        this.senderEmail = senderEmail;
    }

    public void setFailOnUnconfigured(boolean failOnUnconfigured) {
        this.failOnUnconfigured = failOnUnconfigured;
    }

    public void sendOtpEmail(String toEmail, String name, String otpCode, String purpose, int expiryMinutes) {
        String htmlContent = buildOtpHtml(toEmail, name, otpCode, purpose, expiryMinutes);
        if (brevoEmailClient != null && brevoEmailClient.isConfigured()) {
            brevoEmailClient.sendHtml(toEmail, name, "MySlate Verification Code: " + otpCode, htmlContent);
            log.info("[EmailService] Successfully sent OTP email through HTTPS provider to: {}", toEmail);
            return;
        }
        if (!isSmtpConfigured()) {
            log.warn("[EmailService] Neither HTTPS email nor SMTP delivery is configured.");
            if (failOnUnconfigured) {
                throw new com.olp.exception.MailDeliveryException(
                        "Email delivery service is currently not configured. Please contact system administrator.", false);
            }
            return;
        }

        try {
            MimeMessage message = newMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");

            helper.setFrom(senderAddress(), "MySlate");
            helper.setTo(toEmail);
            helper.setSubject("MySlate Verification Code: " + otpCode);

            helper.setText(htmlContent, true);

            deliver(message);
            log.info("[EmailService] Successfully sent OTP email to: {}", toEmail);

        } catch (org.springframework.mail.MailSendException e) {
            log.error("[EmailService] SMTP delivery rejection for {}: {}", toEmail, e.getMessage());
            throw new IllegalArgumentException("Email does not exist or was rejected by the mail server. Please check your email address.");
        } catch (MessagingException e) {
            log.error("[EmailService] Messaging error sending email to {}: {}", toEmail, e.getMessage());
            throw new IllegalArgumentException("Failed to format or send email to " + toEmail + ". Please check your address.");
        } catch (Exception e) {
            log.error("[EmailService] Failed to send email to {}: {}", toEmail, e.getMessage());
            throw new IllegalArgumentException("Email delivery failed: " + e.getMessage());
        }
    }

    private String escapeHtml(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;");
    }

    /**
     * Sends a plain, friendly email to a parent. Throws MailDeliveryException when it cannot be handed over.
     */
    public void sendParentEmail(String toEmail, String name, String subject, String heading,
                                java.util.List<String> paragraphs, String buttonLabel, String link) {
        sendParentEmail(toEmail, name, subject, heading, paragraphs, buttonLabel, link, null, null);
    }

    /** With a small link under the signature, for messages a parent must be able to turn off. */
    public void sendParentEmail(String toEmail, String name, String subject, String heading,
                                java.util.List<String> paragraphs, String buttonLabel, String link,
                                String footerLabel, String footerLink) {
        String footer = footerLink == null ? "" : "<p style=\"font-size:13px;\"><a href=\"" + escapeHtml(footerLink)
                + "\" style=\"color:#6d6a63;\">" + escapeHtml(footerLabel) + "</a></p>";
        StringBuilder body = new StringBuilder();
        for (String paragraph : paragraphs) {
            body.append("<p style=\"color:#4a4d57;font-size:15px;line-height:24px;\">").append(escapeHtml(paragraph)).append("</p>");
        }
        String html = """
                <!DOCTYPE html>
                <html lang="en">
                <body style="margin:0;padding:32px 16px;background:#f6f1e7;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,sans-serif;">
                  <table role="presentation" width="100%%" style="max-width:520px;margin:0 auto;background:#fffdf8;border-radius:18px;border:1px solid #e6dcc9;padding:32px;">
                    <tr><td>
                      <h2 style="color:#2f3440;margin-top:0;">%s</h2>
                      <p style="color:#4a4d57;font-size:15px;">Hello %s,</p>
                      %s
                      <div style="margin:26px 0;"><a href="%s" style="background:#3f6593;color:#ffffff;padding:13px 26px;text-decoration:none;border-radius:999px;font-weight:600;display:inline-block;">%s</a></div>
                      <p style="color:#6d6a63;font-size:13px;">With care,<br>MySlate</p>
                      %s
                    </td></tr>
                  </table>
                </body>
                </html>
                """.formatted(escapeHtml(heading), escapeHtml(name == null || name.isBlank() ? "there" : name.trim()),
                body, escapeHtml(link), escapeHtml(buttonLabel), footer);
        if (!canDeliver()) {
            throw new com.olp.exception.MailDeliveryException("Email delivery is not configured.", false);
        }
        try {
            MimeMessage message = newMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(senderAddress(), "MySlate");
            helper.setTo(toEmail);
            helper.setSubject(subject);
            helper.setText(html, true);
            deliver(message);
        } catch (com.olp.exception.MailDeliveryException e) {
            throw e;
        } catch (Exception e) {
            throw new com.olp.exception.MailDeliveryException("We couldn’t send the email. Please try again shortly.", e);
        }
    }

    /** Same, for messages that must never interrupt what the family is doing. */
    public boolean trySendParentEmail(String toEmail, String name, String subject, String heading,
                                      java.util.List<String> paragraphs, String buttonLabel, String link) {
        return trySendParentEmail(toEmail, name, subject, heading, paragraphs, buttonLabel, link, null, null);
    }

    public boolean trySendParentEmail(String toEmail, String name, String subject, String heading,
                                      java.util.List<String> paragraphs, String buttonLabel, String link,
                                      String footerLabel, String footerLink) {
        try {
            sendParentEmail(toEmail, name, subject, heading, paragraphs, buttonLabel, link, footerLabel, footerLink);
            return true;
        } catch (RuntimeException e) {
            log.error("[EmailService] Parent email could not be sent: {}", e.getMessage());
            return false;
        }
    }

    /**
     * Sends a password reset link to the user's real email address.
     */
    public void sendPasswordResetLinkEmail(String toEmail, String name, String resetLink, int expiryMinutes) {
        String htmlContent = buildResetLinkHtml(toEmail, name, resetLink, expiryMinutes);
        if (brevoEmailClient != null && brevoEmailClient.isConfigured()) {
            brevoEmailClient.sendHtml(toEmail, name, "MySlate Password Reset Request", htmlContent);
            log.info("[EmailService] Successfully sent password reset link through HTTPS provider to: {}", toEmail);
            return;
        }
        if (!isSmtpConfigured()) {
            log.warn("[EmailService] No SMTP username configured. Dispatching reset link to log stream: {}", resetLink);
            if (failOnUnconfigured) {
                throw new com.olp.exception.MailDeliveryException(
                        "Email delivery service is currently not configured. Please contact system administrator.", false);
            }
            return;
        }

        try {
            MimeMessage message = newMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");

            helper.setFrom(senderAddress(), "MySlate");
            helper.setTo(toEmail);
            helper.setSubject("MySlate Password Reset Request");

            helper.setText(htmlContent, true);

            deliver(message);
            log.info("[EmailService] Successfully sent password reset link email to: {}", toEmail);
        } catch (org.springframework.mail.MailSendException e) {
            log.error("[EmailService] SMTP delivery rejection for {}: {}", toEmail, e.getMessage());
            throw new com.olp.exception.MailDeliveryException("Email delivery failed: mail server rejected the recipient address.", e);
        } catch (Exception e) {
            log.warn("[EmailService] Failed to dispatch email via SMTP (will continue with link logged): {}", e.getMessage());
            if (failOnUnconfigured) {
                throw new com.olp.exception.MailDeliveryException("Email delivery failed: " + e.getMessage(), e);
            }
        }
    }

    private String buildResetLinkHtml(String email, String name, String resetLink, int expiryMinutes) {
        String displayName = (name != null && !name.isBlank()) ? name.trim() : email;
        return """
                <!DOCTYPE html>
                <html lang="en">
                <head>
                  <meta charset="UTF-8">
                  <title>Reset Your Password</title>
                </head>
                <body style="margin: 0; padding: 0; background-color: #f7f4f1; font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif;">
                  <table role="presentation" border="0" cellpadding="0" cellspacing="0" width="100%%" style="background-color: #f7f4f1; padding: 48px 16px;">
                    <tr>
                      <td align="center">
                        <table role="presentation" border="0" cellpadding="0" cellspacing="0" width="100%%" style="max-width: 520px; background-color: #ffffff; border-radius: 12px; border: 1px solid #e8e2dc; padding: 32px;">
                          <tr>
                            <td>
                              <h2 style="color: #1e1b19; margin-top: 0;">Password Reset Request</h2>
                              <p style="color: #5a524c; font-size: 14px;">Hello %s,</p>
                              <p style="color: #5a524c; font-size: 14px;">We received a request to reset your MySlate account password. Click the button below to choose a new password. This link is valid for %d minutes and can only be used once.</p>
                              <div style="text-align: center; margin: 32px 0;">
                                <a href="%s" style="background-color: #ff5a36; color: #ffffff; padding: 12px 24px; text-decoration: none; border-radius: 6px; font-weight: 600; display: inline-block;">Reset Password</a>
                              </div>
                              <p style="color: #8a817a; font-size: 12px;">If you did not request a password reset, you can safely ignore this email.</p>
                            </td>
                          </tr>
                        </table>
                      </td>
                    </tr>
                  </table>
                </body>
                </html>
                """.formatted(displayName, expiryMinutes, resetLink);
    }

    private String buildOtpHtml(String email, String name, String otpCode, String purpose, int expiryMinutes) {
        return TransactionalEmailTemplates.otp(email, name, otpCode, purpose, expiryMinutes);
    }
}
