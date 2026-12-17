package com.example.woshield;

/**
 * Safe-place / transit station record supporting offline NightOwl CSV entries
 * and Firebase verified safe places with complete verification and provenance metadata.
 */
public class NightOwlRecord {
    public String recordId;
    public String city;
    public String category; // transport, hospital, pharmacy, food, fuel, public_facility
    public String name;
    public String areaOrLocation;
    public String serviceSubtype;
    public String hoursNote;
    public String evidenceStatus; // known/verified, probable, outdated, unknown
    public double latitude;
    public double longitude;
    public String liveStatus;
    public double distanceKm;

    // Required Module 4 provenance & verification metadata
    public String sourceUrl;
    public String lastVerifiedAt;
    public long expiresAt;
    public String contactDetails;
    public boolean isSynthetic;
    public String coordinatePrecision;
    public String coordinateNote;
    public String verificationStatus; // VERIFIED, PROBABLE, OUTDATED, UNVERIFIED

    public NightOwlRecord(String recordId, String city, String category, String name,
                          String areaOrLocation, String serviceSubtype, String hoursNote,
                          String evidenceStatus, double latitude, double longitude, String liveStatus) {
        this(recordId, city, category, name, areaOrLocation, serviceSubtype, hoursNote,
                evidenceStatus, "", latitude, longitude, "", liveStatus, false, "", "", 0L, "");
    }

    public NightOwlRecord(String recordId, String city, String category, String name,
                          String areaOrLocation, String serviceSubtype, String hoursNote,
                          String evidenceStatus, String sourceUrl, double latitude, double longitude,
                          String lastVerifiedAt, String liveStatus, boolean isSynthetic,
                          String coordinatePrecision, String coordinateNote,
                          long expiresAt, String contactDetails) {
        this.recordId = recordId;
        this.city = city;
        this.category = category;
        this.name = name;
        this.areaOrLocation = areaOrLocation;
        this.serviceSubtype = serviceSubtype;
        this.hoursNote = hoursNote;
        this.evidenceStatus = evidenceStatus != null ? evidenceStatus.trim() : "unknown";
        this.sourceUrl = sourceUrl != null ? sourceUrl.trim() : "";
        this.latitude = latitude;
        this.longitude = longitude;
        this.lastVerifiedAt = lastVerifiedAt != null ? lastVerifiedAt.trim() : "";
        this.liveStatus = liveStatus != null ? liveStatus.trim() : "unknown";
        this.isSynthetic = isSynthetic;
        this.coordinatePrecision = coordinatePrecision != null ? coordinatePrecision.trim() : "";
        this.coordinateNote = coordinateNote != null ? coordinateNote.trim() : "";
        this.expiresAt = expiresAt;
        this.contactDetails = contactDetails != null ? contactDetails.trim() : "";
        this.verificationStatus = deriveVerificationStatus(this.evidenceStatus, this.sourceUrl, this.lastVerifiedAt, this.expiresAt, this.isSynthetic);
    }

    public static String deriveVerificationStatus(String evidenceStatus, String sourceUrl,
                                                  String lastVerifiedAt, long expiresAt, boolean isSynthetic) {
        if (isSynthetic) {
            return "UNVERIFIED";
        }
        if (expiresAt > 0 && System.currentTimeMillis() > expiresAt) {
            return "OUTDATED";
        }
        String ev = evidenceStatus != null ? evidenceStatus.trim().toLowerCase() : "unknown";
        boolean hasSource = sourceUrl != null && !sourceUrl.trim().isEmpty();
        boolean hasVerifiedTime = lastVerifiedAt != null && !lastVerifiedAt.trim().isEmpty();
        if (("known".equals(ev) || "verified".equals(ev)) && hasSource && hasVerifiedTime) {
            return "VERIFIED";
        }
        if ("outdated".equals(ev)) {
            return "OUTDATED";
        }
        if ("probable".equals(ev)) {
            return "PROBABLE";
        }
        return "UNVERIFIED";
    }

    public boolean isVerified() {
        return "VERIFIED".equalsIgnoreCase(verificationStatus);
    }

    public String getVerificationStatusLabel() {
        if (isVerified()) {
            return "VERIFIED";
        }
        if ("OUTDATED".equalsIgnoreCase(verificationStatus)) {
            return "OUTDATED — Reverify";
        }
        if ("PROBABLE".equalsIgnoreCase(verificationStatus)) {
            return "UNVERIFIED (Probable)";
        }
        return "UNVERIFIED";
    }

    public String getCategoryEmoji() {
        if ("transport".equalsIgnoreCase(category)) {
            if ("metro".equalsIgnoreCase(serviceSubtype)) return "🚇";
            if ("night_bus".equalsIgnoreCase(serviceSubtype) || "bus".equalsIgnoreCase(serviceSubtype)) return "🚌";
            if ("railway_station".equalsIgnoreCase(serviceSubtype)) return "🚆";
            return "🚖";
        }
        if ("hospital".equalsIgnoreCase(category)) return "🏥";
        if ("pharmacy".equalsIgnoreCase(category)) return "💊";
        if ("food".equalsIgnoreCase(category)) return "☕";
        if ("fuel".equalsIgnoreCase(category)) return "⛽";
        if ("public_facility".equalsIgnoreCase(category)) return "👮";
        return "📍";
    }

    public NightPlanEngine.Confidence getConfidence() {
        if (isVerified()) return NightPlanEngine.Confidence.KNOWN;
        if ("PROBABLE".equalsIgnoreCase(verificationStatus)) return NightPlanEngine.Confidence.PROBABLE;
        if ("OUTDATED".equalsIgnoreCase(verificationStatus)) return NightPlanEngine.Confidence.OUTDATED;
        return NightPlanEngine.Confidence.UNKNOWN;
    }
}
