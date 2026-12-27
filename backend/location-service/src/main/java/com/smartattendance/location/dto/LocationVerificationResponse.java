package com.smartattendance.location.dto;

public class LocationVerificationResponse {
    private String status;
    private boolean verified;
    private String message;
    private Double distanceMeters;
    private Double allowedRadiusMeters;
    private Double accuracyMeters;
    private Double referenceAccuracyMeters;
    private String locationQuality;
    private boolean retryable;
    private String errorCode;

    public LocationVerificationResponse() {}

    public LocationVerificationResponse(String status, boolean verified, String message) {
        this.status = status;
        this.verified = verified;
        this.message = message;
    }

    public LocationVerificationResponse(String status, boolean verified, String message, Double distanceMeters) {
        this.status = status;
        this.verified = verified;
        this.message = message;
        this.distanceMeters = distanceMeters;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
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

    public Double getDistanceMeters() {
        return distanceMeters;
    }

    public void setDistanceMeters(Double distanceMeters) {
        this.distanceMeters = distanceMeters;
    }

    public Double getAllowedRadiusMeters() {
        return allowedRadiusMeters;
    }

    public void setAllowedRadiusMeters(Double allowedRadiusMeters) {
        this.allowedRadiusMeters = allowedRadiusMeters;
    }

    public Double getAccuracyMeters() {
        return accuracyMeters;
    }

    public void setAccuracyMeters(Double accuracyMeters) {
        this.accuracyMeters = accuracyMeters;
    }

    public Double getReferenceAccuracyMeters() {
        return referenceAccuracyMeters;
    }

    public void setReferenceAccuracyMeters(Double referenceAccuracyMeters) {
        this.referenceAccuracyMeters = referenceAccuracyMeters;
    }

    public String getLocationQuality() {
        return locationQuality;
    }

    public void setLocationQuality(String locationQuality) {
        this.locationQuality = locationQuality;
    }

    public boolean isRetryable() {
        return retryable;
    }

    public void setRetryable(boolean retryable) {
        this.retryable = retryable;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public void setErrorCode(String errorCode) {
        this.errorCode = errorCode;
    }
}
