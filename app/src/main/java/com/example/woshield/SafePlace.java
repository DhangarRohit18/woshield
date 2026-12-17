package com.example.woshield;

import java.io.Serializable;

/**
 * Represents a verified or seeded safe location stored under Firebase Realtime Database
 * ("SafePlaces" or "Users/{uid}/safePlaces").
 */
public class SafePlace implements Serializable {
    private String id;
    private String userId;
    private String name;
    private String category;
    private String address;
    private double latitude;
    private double longitude;
    private boolean hasCoordinates;
    private String notes;
    private boolean trusted;
    private long timestamp;
    private long createdAt;
    private long updatedAt;
    private String sourceUrl;
    private String verificationStatus; // VERIFIED, PROBABLE, OUTDATED, UNVERIFIED
    private long lastVerifiedAt;
    private String operatingHours;
    private String contactDetails;
    private long expiresAt;

    public SafePlace() {
        // Required empty constructor for Firebase deserialization.
        this.trusted = false;
        this.verificationStatus = "UNVERIFIED";
    }

    public SafePlace(
            String id,
            String name,
            String category,
            String address,
            double latitude,
            double longitude,
            String notes,
            long timestamp) {
        this.id = id;
        this.name = name;
        this.category = category;
        this.address = address;
        this.latitude = latitude;
        this.longitude = longitude;
        this.hasCoordinates = latitude != 0.0 || longitude != 0.0;
        this.notes = notes;
        this.trusted = true;
        this.timestamp = timestamp;
        this.createdAt = timestamp;
        this.updatedAt = timestamp;
    }

    public SafePlace(
            String id,
            String userId,
            String name,
            String category,
            String address,
            double latitude,
            double longitude,
            boolean hasCoordinates,
            String notes,
            boolean trusted) {
        this.id = id;
        this.userId = userId;
        this.name = name;
        this.category = category;
        this.address = address;
        this.latitude = latitude;
        this.longitude = longitude;
        this.hasCoordinates = hasCoordinates;
        this.notes = notes;
        this.trusted = trusted;
        long now = System.currentTimeMillis();
        this.timestamp = now;
        this.createdAt = now;
        this.updatedAt = now;
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getUserId() { return userId; }
    public void setUserId(String userId) { this.userId = userId; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }

    public String getAddress() { return address; }
    public void setAddress(String address) { this.address = address; }

    public double getLatitude() { return latitude; }
    public void setLatitude(double latitude) { this.latitude = latitude; }

    public double getLongitude() { return longitude; }
    public void setLongitude(double longitude) { this.longitude = longitude; }

    public boolean isHasCoordinates() { return hasCoordinates; }
    public void setHasCoordinates(boolean hasCoordinates) { this.hasCoordinates = hasCoordinates; }

    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }

    public boolean isTrusted() { return trusted; }
    public void setTrusted(boolean trusted) { this.trusted = trusted; }

    public long getTimestamp() { return timestamp; }
    public void setTimestamp(long timestamp) { this.timestamp = timestamp; }

    public long getCreatedAt() { return createdAt; }
    public void setCreatedAt(long createdAt) { this.createdAt = createdAt; }

    public long getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(long updatedAt) { this.updatedAt = updatedAt; }

    public String getSourceUrl() { return sourceUrl; }
    public void setSourceUrl(String sourceUrl) { this.sourceUrl = sourceUrl; }

    public String getVerificationStatus() {
        return verificationStatus != null ? verificationStatus : "UNVERIFIED";
    }
    public void setVerificationStatus(String verificationStatus) { this.verificationStatus = verificationStatus; }

    public long getLastVerifiedAt() { return lastVerifiedAt; }
    public void setLastVerifiedAt(long lastVerifiedAt) { this.lastVerifiedAt = lastVerifiedAt; }

    public String getOperatingHours() { return operatingHours; }
    public void setOperatingHours(String operatingHours) { this.operatingHours = operatingHours; }

    public String getContactDetails() { return contactDetails; }
    public void setContactDetails(String contactDetails) { this.contactDetails = contactDetails; }

    public long getExpiresAt() { return expiresAt; }
    public void setExpiresAt(long expiresAt) { this.expiresAt = expiresAt; }

    public boolean isVerified(long nowMs) {
        if (!"VERIFIED".equalsIgnoreCase(verificationStatus)) return false;
        if (expiresAt > 0 && nowMs > expiresAt) return false;
        return lastVerifiedAt > 0 && sourceUrl != null && !sourceUrl.trim().isEmpty();
    }
}
