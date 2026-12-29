package com.olp.service;

import java.io.IOException;
import java.time.Duration;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.HtmlUtils;

import com.olp.exception.MailDeliveryException;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;

/**
 * HTTPS email transport for hosts, such as Render free services, that block SMTP ports.
 *
 * <p>Without a provider, local development can set {@code LOCAL_MAIL_DIR} to write each email to a folder
 * instead. The files contain sign-in codes and links, so never set it on a shared server.</p>
 */
@Component
public class BrevoEmailClient {
    private static final Logger log = LoggerFactory.getLogger(BrevoEmailClient.class);
    private static final Pattern ERROR_CODE = Pattern.compile("\"code\"\\s*:\\s*\"([a-z_]{1,40})\"");
    private static final String SEND_URL = "https://api.brevo.com/v3/smtp/email";

    private final RestTemplate client;
    private final String apiKey;
    private final String fromAddress;
    private final String fromName;
    @Value("${app.mail.local-dir:${LOCAL_MAIL_DIR:}}")
    private String localDir = "";

    public BrevoEmailClient(
            RestTemplateBuilder builder,
            @Value("${app.mail.brevo-api-key:${BREVO_API_KEY:}}") String apiKey,
            @Value("${app.mail.from-address:${MAIL_FROM_ADDRESS:}}") String fromAddress,
            @Value("${app.mail.from-name:${MAIL_FROM_NAME:MySlate}}") String fromName) {
        this.client = builder
                .setConnectTimeout(Duration.ofSeconds(5))
                .setReadTimeout(Duration.ofSeconds(10))
                .build();
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.fromAddress = fromAddress == null ? "" : fromAddress.trim();
        this.fromName = fromName == null || fromName.isBlank() ? "MySlate" : fromName.trim();
    }

    public boolean isConfigured() {
        return hasProvider() || !localDir.isBlank();
    }

    private boolean hasProvider() {
        return !apiKey.isBlank() && !fromAddress.isBlank();
    }

    void setLocalDir(String localDir) {
        this.localDir = localDir;
    }

    public void sendHtml(String toAddress, String toName, String subject, String html) {
        send(toAddress, toName, subject, html, List.of());
    }

    public void sendHtmlWithAttachment(String toAddress, String toName, String subject, String html,
                                       String filename, String attachmentHtml) {
        send(toAddress, toName, subject, html, List.of(Map.of(
                "name", filename,
                "content", Base64.getEncoder().encodeToString(attachmentHtml.getBytes(StandardCharsets.UTF_8)))));
    }

    /** Sends a message that was built for SMTP, keeping its subject, HTML and attachments. */
    public void sendMime(MimeMessage message) {
        try {
            message.saveChanges();
            InternetAddress to = (InternetAddress) message.getRecipients(Message.RecipientType.TO)[0];
            StringBuilder html = new StringBuilder();
            StringBuilder text = new StringBuilder();
            List<Map<String, String>> attachments = new ArrayList<>();
            collectParts(message, html, text, attachments);
            String body = !html.isEmpty() ? html.toString()
                    : "<div style=\"white-space:pre-wrap;font-family:Arial,sans-serif\">"
                            + HtmlUtils.htmlEscape(text.toString()) + "</div>";
            send(to.getAddress(), to.getPersonal(), message.getSubject(), body, attachments);
        } catch (MessagingException | IOException ex) {
            throw new MailDeliveryException("The email could not be prepared for delivery.", ex);
        }
    }

    private static void collectParts(Part part, StringBuilder html, StringBuilder text,
                                     List<Map<String, String>> attachments) throws MessagingException, IOException {
        if (part.isMimeType("multipart/*")) {
            Multipart parts = (Multipart) part.getContent();
            for (int i = 0; i < parts.getCount(); i++) {
                collectParts(parts.getBodyPart(i), html, text, attachments);
            }
        } else if (part.getFileName() != null) {
            attachments.add(Map.of(
                    "name", part.getFileName(),
                    "content", Base64.getEncoder().encodeToString(part.getInputStream().readAllBytes())));
        } else if (part.isMimeType("text/html")) {
            html.append(part.getContent());
        } else if (part.isMimeType("text/plain")) {
            text.append(part.getContent());
        }
    }

    private void send(String toAddress, String toName, String subject, String html,
                      List<Map<String, String>> attachments) {
        if (!isConfigured()) {
            throw new MailDeliveryException("HTTPS email delivery is not configured.", false);
        }
        if (!hasProvider()) {
            saveLocally(toAddress, subject, html);
            return;
        }

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("api-key", apiKey);
        Map<String, Object> payload = new LinkedHashMap<>(Map.of(
                "sender", Map.of("email", fromAddress, "name", fromName),
                "to", List.of(Map.of(
                        "email", toAddress,
                        "name", toName == null || toName.isBlank() ? toAddress : toName.trim())),
                "subject", subject,
                "htmlContent", html));
        if (!attachments.isEmpty()) {
            payload.put("attachment", attachments);
        }
        try {
            client.postForEntity(SEND_URL, new HttpEntity<>(payload, headers), String.class);
        } catch (RestClientException ex) {
            // Said here once, because parents only see a general message. A safety alert is still tried again later:
            // a wrong key or a blocked address is something the operator can put right within hours.
            log.error("Brevo did not take an email: {}", reasonFor(ex));
            throw new MailDeliveryException("Email provider rejected or could not deliver the request.", true, ex);
        }
    }

    /** The status and Brevo's own error code. Never its message, which can repeat the parent's address. */
    static String reasonFor(RestClientException ex) {
        if (!(ex instanceof RestClientResponseException refused)) return "no answer (" + ex.getClass().getSimpleName() + ")";
        Matcher code = ERROR_CODE.matcher(refused.getResponseBodyAsString());
        return "HTTP " + refused.getStatusCode().value() + (code.find() ? " " + code.group(1) : "");
    }

    private void saveLocally(String toAddress, String subject, String html) {
        String name = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS"))
                + "-" + subject.replaceAll("[^A-Za-z0-9]+", "-") + ".html";
        try {
            Path folder = Files.createDirectories(Path.of(localDir));
            Files.writeString(folder.resolve(name), "<meta charset=\"utf-8\"><p>To: " + HtmlUtils.htmlEscape(toAddress)
                    + "<br>Subject: " + HtmlUtils.htmlEscape(subject) + "</p>" + html);
        } catch (IOException ex) {
            throw new MailDeliveryException("The email could not be saved to the local mail folder.", ex);
        }
    }
}
