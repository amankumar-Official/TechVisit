package com.techvisit.support;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Profile;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.stereotype.Component;

/**
 * Captures outbound SMTP registration messages in memory under the {@code test} profile
 * without sending real network emails during automated integration tests.
 */
@Component
@Primary
@Profile("test")
public class RecordingTestJavaMailSender extends JavaMailSenderImpl {

    private static final Pattern OTP_PATTERN = Pattern.compile("\\b(\\d{6})\\b");

    private final List<SimpleMailMessage> sentMessages = new CopyOnWriteArrayList<>();
    private final Map<String, String> lastOtpByEmail = new ConcurrentHashMap<>();

    @Override
    public void send(SimpleMailMessage simpleMessage) throws MailException {
        sentMessages.add(simpleMessage);
        if (simpleMessage.getTo() != null && simpleMessage.getText() != null) {
            Matcher matcher = OTP_PATTERN.matcher(simpleMessage.getText());
            if (matcher.find()) {
                String otp = matcher.group(1);
                for (String to : simpleMessage.getTo()) {
                    if (to != null) {
                        lastOtpByEmail.put(to.trim().toLowerCase(Locale.ROOT), otp);
                    }
                }
            }
        }
    }

    @Override
    public void send(SimpleMailMessage... simpleMessages) throws MailException {
        if (simpleMessages == null) {
            return;
        }
        for (SimpleMailMessage msg : simpleMessages) {
            send(msg);
        }
    }

    public String getLastOtpFor(String email) {
        if (email == null) {
            return null;
        }
        return lastOtpByEmail.get(email.trim().toLowerCase(Locale.ROOT));
    }

    public void clear() {
        sentMessages.clear();
        lastOtpByEmail.clear();
    }
}
