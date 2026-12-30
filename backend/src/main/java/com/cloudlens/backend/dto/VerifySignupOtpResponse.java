package com.cloudlens.backend.dto;

public class VerifySignupOtpResponse {

    private boolean verified;
    private String message;
    private long verificationExpiresInSeconds;

    public VerifySignupOtpResponse() {
    }

    public VerifySignupOtpResponse(boolean verified, String message, long verificationExpiresInSeconds) {
        this.verified = verified;
        this.message = message;
        this.verificationExpiresInSeconds = verificationExpiresInSeconds;
    }

    public boolean isVerified() {
        return verified;
    }

    public void setVerified(boolean verified) {
        this.verified = verified;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public long getVerificationExpiresInSeconds() {
        return verificationExpiresInSeconds;
    }

    public void setVerificationExpiresInSeconds(long verificationExpiresInSeconds) {
        this.verificationExpiresInSeconds = verificationExpiresInSeconds;
    }
}
