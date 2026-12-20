package com.techvisit.exception;

/**
 * Thrown when outbound email OTP delivery is not configured or fails cleanly over SMTP.
 */
public class EmailDeliveryException extends RuntimeException {

    public EmailDeliveryException(String message) {
        super(message);
    }
}
