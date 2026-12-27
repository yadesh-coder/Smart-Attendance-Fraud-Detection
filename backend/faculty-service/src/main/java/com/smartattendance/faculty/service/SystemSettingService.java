package com.smartattendance.faculty.service;

import com.smartattendance.faculty.entity.SystemSettingEntity;
import com.smartattendance.faculty.exception.FacultyException;
import com.smartattendance.faculty.repository.SystemSettingRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

@Service
public class SystemSettingService {

    private static final Logger log = LoggerFactory.getLogger(SystemSettingService.class);

    public static final String KEY_GEO_RADIUS = "geoFencingRadiusMeters";
    public static final String KEY_FACE_THRESHOLD = "faceRecognitionThreshold";
    public static final String KEY_QR_VALIDITY = "qrCodeValiditySeconds";
    public static final String KEY_REQUIRE_DEVICE = "requireDeviceVerification";
    public static final String KEY_ALLOW_PROXY_APPEAL = "allowProxyAppeal";
    public static final String KEY_NOTIFY_CRITICAL_FRAUD = "notifyOnCriticalFraud";

    private static final Set<String> ALLOWED_KEYS = new LinkedHashSet<>(List.of(
            KEY_GEO_RADIUS,
            KEY_FACE_THRESHOLD,
            KEY_QR_VALIDITY,
            KEY_REQUIRE_DEVICE,
            KEY_ALLOW_PROXY_APPEAL,
            KEY_NOTIFY_CRITICAL_FRAUD
    ));

    private static final Map<String, Object> DEFAULTS;
    static {
        Map<String, Object> d = new LinkedHashMap<>();
        d.put(KEY_GEO_RADIUS, 50);
        d.put(KEY_FACE_THRESHOLD, 0.82);
        d.put(KEY_QR_VALIDITY, 30);
        d.put(KEY_REQUIRE_DEVICE, true);
        d.put(KEY_ALLOW_PROXY_APPEAL, true);
        d.put(KEY_NOTIFY_CRITICAL_FRAUD, true);
        DEFAULTS = Collections.unmodifiableMap(d);
    }

    /**
     * Documents runtime enforcement honestly so callers know which keys are persisted preferences
     * vs currently enforced inside other microservices.
     */
    public static final Map<String, String> CONSUMPTION_NOTES = Map.of(
            KEY_GEO_RADIUS, "PREFERENCE_ONLY (location-service currently enforces session.allowedRadiusMeters)",
            KEY_FACE_THRESHOLD, "PREFERENCE_ONLY (face-service currently enforces constant SIMILARITY_THRESHOLD=0.82)",
            KEY_QR_VALIDITY, "PREFERENCE_ONLY (attendance-service currently enforces session-level qrExpiresAt)",
            KEY_REQUIRE_DEVICE, "PREFERENCE_ONLY (attendance/device services enforce registered device checks unconditionally)",
            KEY_ALLOW_PROXY_APPEAL, "PREFERENCE_ONLY (no appeal workflow backend consumer wired yet)",
            KEY_NOTIFY_CRITICAL_FRAUD, "PREFERENCE_ONLY (no email/alert dispatcher consumer wired yet)"
    );

    private final SystemSettingRepository settingRepository;
    private final AdminActivityService activityService;

    public SystemSettingService(SystemSettingRepository settingRepository,
                                AdminActivityService activityService) {
        this.settingRepository = settingRepository;
        this.activityService = activityService;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> getSettings() {
        List<SystemSettingEntity> rows;
        try {
            rows = settingRepository.findAll();
        } catch (Exception ex) {
            log.error("Unable to read system_settings table: {}", ex.getMessage());
            throw new FacultyException("System settings storage is currently unavailable.", HttpStatus.SERVICE_UNAVAILABLE);
        }

        Map<String, Object> result = new LinkedHashMap<>(DEFAULTS);
        long maxVersion = 0L;
        for (SystemSettingEntity row : rows) {
            if (ALLOWED_KEYS.contains(row.getSettingKey())) {
                result.put(row.getSettingKey(), parseValue(row.getSettingKey(), row.getSettingValue()));
                if (row.getVersion() != null && row.getVersion() > maxVersion) {
                    maxVersion = row.getVersion();
                }
            }
        }
        result.put("version", maxVersion);
        return result;
    }

    @Transactional
    public Map<String, Object> updateSettings(Map<String, Object> incoming, String updatedBy) {
        if (incoming == null || incoming.isEmpty()) {
            throw new FacultyException("Settings payload cannot be empty.", HttpStatus.BAD_REQUEST);
        }

        Long expectedVersion = null;
        if (incoming.containsKey("version") && incoming.get("version") != null) {
            expectedVersion = parseExpectedVersion(incoming.get("version"));
        }

        List<String> unknownKeys = new ArrayList<>();
        for (String key : incoming.keySet()) {
            if (!"version".equals(key) && !ALLOWED_KEYS.contains(key)) {
                unknownKeys.add(key);
            }
        }
        if (!unknownKeys.isEmpty()) {
            throw new FacultyException("Unsupported setting key(s): " + String.join(", ", unknownKeys), HttpStatus.BAD_REQUEST);
        }

        // Validate all submitted values before writing anything
        Map<String, Object> validated = new LinkedHashMap<>();
        for (Map.Entry<String, Object> entry : incoming.entrySet()) {
            if ("version".equals(entry.getKey())) continue;
            validated.put(entry.getKey(), validateValue(entry.getKey(), entry.getValue()));
        }

        List<SystemSettingEntity> existingRows;
        try {
            existingRows = settingRepository.findAll();
        } catch (Exception ex) {
            log.error("Unable to query system_settings table for update: {}", ex.getMessage());
            throw new FacultyException("System settings storage is currently unavailable.", HttpStatus.SERVICE_UNAVAILABLE);
        }

        Map<String, SystemSettingEntity> byKey = new HashMap<>();
        long currentMaxVersion = 0L;
        for (SystemSettingEntity row : existingRows) {
            byKey.put(row.getSettingKey(), row);
            if (row.getVersion() != null && row.getVersion() > currentMaxVersion) {
                currentMaxVersion = row.getVersion();
            }
        }

        if (expectedVersion != null && !expectedVersion.equals(currentMaxVersion)) {
            throw new FacultyException(
                    "System settings were modified by another administrator (expected version " + expectedVersion +
                            ", current version " + currentMaxVersion + "). Please reload and try again.",
                    HttpStatus.CONFLICT
            );
        }

        List<String> changes = new ArrayList<>();
        try {
            for (Map.Entry<String, Object> entry : validated.entrySet()) {
                String key = entry.getKey();
                String newRaw = String.valueOf(entry.getValue());
                SystemSettingEntity entity = byKey.get(key);
                if (entity == null) {
                    String defaultRaw = String.valueOf(DEFAULTS.get(key));
                    entity = new SystemSettingEntity(key, newRaw, updatedBy != null ? updatedBy : "system");
                    settingRepository.saveAndFlush(entity);
                    if (!defaultRaw.equals(newRaw)) {
                        changes.add(key + "=" + defaultRaw + "->" + newRaw);
                    }
                } else if (!newRaw.equals(entity.getSettingValue())) {
                    String oldRaw = entity.getSettingValue();
                    entity.setSettingValue(newRaw);
                    entity.setUpdatedBy(updatedBy != null ? updatedBy : "system");
                    settingRepository.saveAndFlush(entity);
                    changes.add(key + "=" + oldRaw + "->" + newRaw);
                }
            }
        } catch (OptimisticLockingFailureException ex) {
            throw new FacultyException("Concurrent settings update detected. Please reload and retry.", HttpStatus.CONFLICT);
        }

        if (!changes.isEmpty()) {
            activityService.recordCurrentActorActivity(
                    "SETTINGS_UPDATED",
                    "SYSTEM_SETTINGS",
                    "global",
                    "Updated system settings: " + String.join(", ", changes)
            );
        }

        return getSettings();
    }

    private Long parseExpectedVersion(Object raw) {
        if (raw instanceof Number n) {
            return n.longValue();
        }
        try {
            return Long.parseLong(String.valueOf(raw).trim());
        } catch (NumberFormatException ex) {
            throw new FacultyException("Invalid settings version value.", HttpStatus.BAD_REQUEST);
        }
    }

    private Object validateValue(String key, Object raw) {
        if (raw == null) {
            throw new FacultyException("Setting '" + key + "' cannot be null.", HttpStatus.BAD_REQUEST);
        }
        return switch (key) {
            case KEY_GEO_RADIUS -> {
                int v = parseInt(key, raw);
                if (v < 10 || v > 5000) {
                    throw new FacultyException("geoFencingRadiusMeters must be between 10 and 5000 meters.", HttpStatus.BAD_REQUEST);
                }
                yield v;
            }
            case KEY_QR_VALIDITY -> {
                int v = parseInt(key, raw);
                if (v < 5 || v > 600) {
                    throw new FacultyException("qrCodeValiditySeconds must be between 5 and 600 seconds.", HttpStatus.BAD_REQUEST);
                }
                yield v;
            }
            case KEY_FACE_THRESHOLD -> {
                double d = parseDouble(key, raw);
                if (!Double.isFinite(d) || d < 0.50 || d > 0.99) {
                    throw new FacultyException("faceRecognitionThreshold must be a ratio between 0.50 and 0.99.", HttpStatus.BAD_REQUEST);
                }
                yield Math.round(d * 100.0) / 100.0;
            }
            case KEY_REQUIRE_DEVICE, KEY_ALLOW_PROXY_APPEAL, KEY_NOTIFY_CRITICAL_FRAUD -> parseBool(key, raw);
            default -> throw new FacultyException("Unsupported setting key: " + key, HttpStatus.BAD_REQUEST);
        };
    }

    private Object parseValue(String key, String raw) {
        try {
            return switch (key) {
                case KEY_GEO_RADIUS, KEY_QR_VALIDITY -> Integer.parseInt(raw.trim());
                case KEY_FACE_THRESHOLD -> {
                    double d = Double.parseDouble(raw.trim());
                    // Normalize legacy integer percentage if ever stored manually (e.g., 85 -> 0.85)
                    if (d > 1.0 && d <= 100.0) {
                        yield Math.round((d / 100.0) * 100.0) / 100.0;
                    }
                    yield d;
                }
                case KEY_REQUIRE_DEVICE, KEY_ALLOW_PROXY_APPEAL, KEY_NOTIFY_CRITICAL_FRAUD -> Boolean.parseBoolean(raw.trim());
                default -> raw;
            };
        } catch (Exception ex) {
            return DEFAULTS.get(key);
        }
    }

    private int parseInt(String key, Object raw) {
        if (raw instanceof Boolean) {
            throw new FacultyException("Setting '" + key + "' must be an integer.", HttpStatus.BAD_REQUEST);
        }
        try {
            if (raw instanceof Integer i) return i;
            if (raw instanceof Long l) return Math.toIntExact(l);
            if (raw instanceof Number n) {
                double d = n.doubleValue();
                if (!Double.isFinite(d) || Math.floor(d) != d) {
                    throw new FacultyException("Setting '" + key + "' must be a whole number.", HttpStatus.BAD_REQUEST);
                }
                return (int) d;
            }
            String s = String.valueOf(raw).trim();
            return Integer.parseInt(s);
        } catch (FacultyException fe) {
            throw fe;
        } catch (Exception ex) {
            throw new FacultyException("Setting '" + key + "' must be a valid integer.", HttpStatus.BAD_REQUEST);
        }
    }

    private double parseDouble(String key, Object raw) {
        if (raw instanceof Boolean) {
            throw new FacultyException("Setting '" + key + "' must be a number.", HttpStatus.BAD_REQUEST);
        }
        try {
            if (raw instanceof Number n) return n.doubleValue();
            return Double.parseDouble(String.valueOf(raw).trim());
        } catch (Exception ex) {
            throw new FacultyException("Setting '" + key + "' must be a valid number.", HttpStatus.BAD_REQUEST);
        }
    }

    private boolean parseBool(String key, Object raw) {
        if (raw instanceof Boolean b) return b;
        String s = String.valueOf(raw).trim().toLowerCase();
        if ("true".equals(s)) return true;
        if ("false".equals(s)) return false;
        throw new FacultyException("Setting '" + key + "' must be a boolean (true/false).", HttpStatus.BAD_REQUEST);
    }
}
