package com.cloudlens.backend.service;

import com.cloudlens.backend.exception.EmailDeliveryException;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;

@Service
public class EmailService {

    private static final Logger log = LoggerFactory.getLogger(EmailService.class);

    private final JavaMailSender javaMailSender;
    private final String mailHost;
    private final String mailFrom;

    public EmailService(JavaMailSender javaMailSender,
                        @Value("${spring.mail.host:}") String mailHost,
                        @Value("${cloudlens.mail.from:}") String mailFrom) {
        this.javaMailSender = javaMailSender;
        this.mailHost = mailHost != null ? mailHost.trim() : "";
        this.mailFrom = mailFrom != null ? mailFrom.trim() : "";
    }

    /**
     * Sends a CloudLens signup verification email containing the six-digit OTP.
     * Throws {@link EmailDeliveryException} if SMTP is unconfigured or delivery fails.
     */
    public void sendSignupOtpEmail(String recipientEmail, String otp, int expiryMinutes) {
        if (mailHost.isEmpty() || mailFrom.isEmpty()) {
            log.warn("SMTP email delivery attempted without MAIL_HOST or MAIL_FROM configured.");
            throw new EmailDeliveryException("Email delivery service is not configured. Please try again later.");
        }

        try {
            MimeMessage message = javaMailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, StandardCharsets.UTF_8.name());
            helper.setFrom(mailFrom);
            helper.setTo(recipientEmail);
            helper.setSubject("CloudLens — Your Email Verification Code");
            helper.setText(buildPlainTextBody(otp, expiryMinutes), buildHtmlBody(otp, expiryMinutes));

            javaMailSender.send(message);
        } catch (MessagingException | MailException ex) {
            log.error("Failed to deliver verification email via SMTP: {}", ex.getMessage());
            throw new EmailDeliveryException("Unable to send verification email right now. Please try again later.", ex);
        }
    }

    private String buildPlainTextBody(String otp, int expiryMinutes) {
        return "CloudLens Email Verification\n\n"
                + "Use the following 6-digit verification code to complete your CloudLens registration:\n\n"
                + otp + "\n\n"
                + "This code expires in " + expiryMinutes + " minutes.\n\n"
                + "If you did not request to create a CloudLens account, you can safely ignore this email.";
    }

    private String buildHtmlBody(String otp, int expiryMinutes) {
        return """
                <!DOCTYPE html>
                <html lang="en">
                <head>
                  <meta charset="UTF-8" />
                  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
                  <title>CloudLens Verification Code</title>
                </head>
                <body style="margin:0;padding:0;background-color:#f8fafc;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;color:#0f172a;">
                  <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" style="padding:32px 16px;">
                    <tr>
                      <td align="center">
                        <table role="presentation" width="100%%" cellspacing="0" cellpadding="0" style="max-width:520px;background-color:#ffffff;border:1px solid #e2e8f0;border-radius:12px;padding:32px;">
                          <tr>
                            <td>
                              <div style="font-size:20px;font-weight:700;color:#7c3aed;letter-spacing:-0.02em;margin-bottom:8px;">CloudLens</div>
                              <h1 style="margin:0 0 12px 0;font-size:22px;font-weight:700;color:#0f172a;">Verify your email address</h1>
                              <p style="margin:0 0 24px 0;font-size:15px;line-height:1.6;color:#475569;">
                                Enter the verification code below to continue creating your CloudLens account.
                              </p>
                              <div style="background-color:#f8fafc;border:1px solid #e2e8f0;border-radius:8px;padding:20px;text-align:center;margin-bottom:24px;">
                                <span style="font-family:'Courier New',Courier,monospace;font-size:32px;font-weight:700;letter-spacing:0.25em;color:#0f172a;">%s</span>
                              </div>
                              <p style="margin:0 0 16px 0;font-size:14px;line-height:1.6;color:#475569;">
                                This code will expire in <strong>%d minutes</strong>. Do not share this code with anyone.
                              </p>
                              <hr style="border:none;border-top:1px solid #e2e8f0;margin:24px 0;" />
                              <p style="margin:0;font-size:13px;line-height:1.5;color:#64748b;">
                                If you did not request registration on CloudLens, you can safely ignore this email.
                              </p>
                            </td>
                          </tr>
                        </table>
                      </td>
                    </tr>
                  </table>
                </body>
                </html>
                """.formatted(otp, expiryMinutes);
    }
}
