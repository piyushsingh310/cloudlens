package com.cloudlens.backend.dto;

public class SendSignupOtpResponse {

    private String message;
    private int cooldownSeconds;
    private int expiresInSeconds;

    public SendSignupOtpResponse() {
    }

    public SendSignupOtpResponse(String message, int cooldownSeconds, int expiresInSeconds) {
        this.message = message;
        this.cooldownSeconds = cooldownSeconds;
        this.expiresInSeconds = expiresInSeconds;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public int getCooldownSeconds() {
        return cooldownSeconds;
    }

    public void setCooldownSeconds(int cooldownSeconds) {
        this.cooldownSeconds = cooldownSeconds;
    }

    public int getExpiresInSeconds() {
        return expiresInSeconds;
    }

    public void setExpiresInSeconds(int expiresInSeconds) {
        this.expiresInSeconds = expiresInSeconds;
    }
}
