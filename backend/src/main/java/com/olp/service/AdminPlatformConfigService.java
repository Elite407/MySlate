package com.olp.service;

import com.olp.dto.*;
import com.olp.entity.IntegrationConfig;
import com.olp.entity.PlatformSetting;
import com.olp.entity.User;
import com.olp.exception.ResourceNotFoundException;
import com.olp.repository.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Service covering:
 * - ADM-032 (FR-A29): Platform-wide settings (certificate templates, AI assistant availability, gamification toggle)
 * - ADM-048 (FR-A32): Third-party integrations (PAYMENT_GATEWAY, CDN_STORAGE, AI_SERVICE) with masked credentials
 * - ADM-034 (FR-A30): Data-retention and privacy-compliance policies, export, and erasure
 */
@Service
public class AdminPlatformConfigService {

    private static final String CAT_PLATFORM = "PLATFORM";
    private static final String CAT_COMPLIANCE = "COMPLIANCE";

    private static final String KEY_CERT_TEMPLATE = "certificate.template";
    private static final String KEY_CERT_ISSUER = "certificate.issuer_name";
    private static final String KEY_AI_ENABLED = "ai_assistant.enabled";
    private static final String KEY_GAMIFICATION_ENABLED = "gamification.enabled";
    /**
     * Option B child safety: peer leaderboards are off unless an admin explicitly turns them on.
     * The fallback is "false", so a missing row keeps them off.
     */
    static final String KEY_LEADERBOARD_ENABLED = "gamification.leaderboard_enabled";

    private static final String KEY_RET_USER_DAYS = "retention.user_account_days";
    private static final String KEY_RET_PURGE_DAYS = "retention.deleted_user_purge_days";
    private static final String KEY_RET_EXAM_LOG_DAYS = "retention.exam_monitoring_log_days";
    private static final String KEY_RET_AUDIT_DAYS = "retention.audit_log_days";
    private static final String KEY_PRIV_CONSENT = "privacy.require_explicit_consent";
    private static final String KEY_PRIV_AUTO_ANON = "privacy.auto_anonymize_on_delete";

    private static final Set<String> ALLOWED_INTEGRATION_TYPES = Set.of("PAYMENT_GATEWAY", "CDN_STORAGE", "AI_SERVICE");

    private final PlatformSettingRepository settingRepository;
    private final IntegrationConfigRepository integrationRepository;
    private final UserRepository userRepository;
    private final EnrollmentRepository enrollmentRepository;
    private final PaymentRepository paymentRepository;
    private final AdminService adminService;
    private final AdminAuditService adminAuditService;
    @Autowired(required = false)
    private ExamMonitoringLogRepository examMonitoringLogRepository;
    @Autowired(required = false)
    private AdminAuditLogRepository adminAuditLogRepository;

    @Autowired
    public AdminPlatformConfigService(
            PlatformSettingRepository settingRepository,
            IntegrationConfigRepository integrationRepository,
            UserRepository userRepository,
            @Autowired(required = false) EnrollmentRepository enrollmentRepository,
            @Autowired(required = false) PaymentRepository paymentRepository,
            @Autowired(required = false) AdminService adminService,
            @Autowired(required = false) AdminAuditService adminAuditService) {
        this.settingRepository = settingRepository;
        this.integrationRepository = integrationRepository;
        this.userRepository = userRepository;
        this.enrollmentRepository = enrollmentRepository;
        this.paymentRepository = paymentRepository;
        this.adminService = adminService;
        this.adminAuditService = adminAuditService;
    }

    // =========================================================================
    // ADM-032: Platform-wide Settings
    // =========================================================================

    @Transactional(readOnly = true)
    public PlatformSettingsResponse getPlatformSettings() {
        List<PlatformSetting> settings = settingRepository.findByCategoryOrderBySettingKeyAsc(CAT_PLATFORM);
        Map<String, String> map = new LinkedHashMap<>();
        LocalDateTime latest = null;
        for (PlatformSetting s : settings) {
            map.put(s.getSettingKey(), s.getSettingValue());
            if (latest == null || (s.getUpdatedAt() != null && s.getUpdatedAt().isAfter(latest))) {
                latest = s.getUpdatedAt();
            }
        }

        String certTemplate = map.getOrDefault(KEY_CERT_TEMPLATE, "CLASSIC_GOLD");
        String certIssuer = map.getOrDefault(KEY_CERT_ISSUER, "Online Learning Platform");
        boolean aiEnabled = Boolean.parseBoolean(map.getOrDefault(KEY_AI_ENABLED, "true"));
        boolean gamifEnabled = Boolean.parseBoolean(map.getOrDefault(KEY_GAMIFICATION_ENABLED, "true"));

        Map<String, String> extras = new LinkedHashMap<>(map);
        extras.remove(KEY_CERT_TEMPLATE);
        extras.remove(KEY_CERT_ISSUER);
        extras.remove(KEY_AI_ENABLED);
        extras.remove(KEY_GAMIFICATION_ENABLED);

        return new PlatformSettingsResponse(certTemplate, certIssuer, aiEnabled, gamifEnabled, extras, latest);
    }

    @Transactional(readOnly = true)
    public boolean isAiAssistantEnabled() {
        return Boolean.parseBoolean(readPlatformSettingValue(KEY_AI_ENABLED, "true"));
    }

    @Transactional(readOnly = true)
    public boolean isGamificationEnabled() {
        return Boolean.parseBoolean(readPlatformSettingValue(KEY_GAMIFICATION_ENABLED, "true"));
    }

    /**
     * Platform-wide leaderboard kill switch. Leaderboards require gamification to be on <em>and</em> this
     * flag to be explicitly enabled; it defaults to off because learners are children (COPPA / no public
     * peer ranking). Per-course instructor toggles can only narrow this further, never widen it.
     */
    @Transactional(readOnly = true)
    public boolean isLeaderboardEnabled() {
        return isGamificationEnabled()
                && Boolean.parseBoolean(readPlatformSettingValue(KEY_LEADERBOARD_ENABLED, "false"));
    }

    @Transactional(readOnly = true)
    public String getCertificateIssuerName() {
        return readPlatformSettingValue(KEY_CERT_ISSUER, "Online Learning Platform");
    }

    @Transactional(readOnly = true)
    public boolean isIntegrationEnabled(String integrationType) {
        if (integrationRepository == null || integrationType == null || integrationType.isBlank()) {
            return true;
        }
        String normalized = integrationType.trim().toUpperCase(Locale.ROOT).replace("-", "_");
        return integrationRepository.findByIntegrationType(normalized)
                .map(IntegrationConfig::isEnabled)
                .orElse(true);
    }

    private String readPlatformSettingValue(String key, String fallback) {
        if (settingRepository == null) {
            return fallback;
        }
        return settingRepository.findBySettingKey(key)
                .map(PlatformSetting::getSettingValue)
                .filter(v -> v != null && !v.isBlank())
                .orElse(fallback);
    }

    @Transactional
    public PlatformSettingsResponse updatePlatformSettings(User actor, PlatformSettingsUpdateRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Platform settings update request is required");
        }
        if (request.getCertificateTemplate() != null && !request.getCertificateTemplate().isBlank()) {
            upsertSetting(KEY_CERT_TEMPLATE, request.getCertificateTemplate().trim(), CAT_PLATFORM,
                    "Default certificate template identifier", actor);
        }
        if (request.getCertificateIssuerName() != null && !request.getCertificateIssuerName().isBlank()) {
            upsertSetting(KEY_CERT_ISSUER, request.getCertificateIssuerName().trim(), CAT_PLATFORM,
                    "Certificate issuer display name", actor);
        }
        if (request.getAiAssistantEnabled() != null) {
            upsertSetting(KEY_AI_ENABLED, String.valueOf(request.getAiAssistantEnabled()), CAT_PLATFORM,
                    "Global AI assistant availability", actor);
        }
        if (request.getGamificationEnabled() != null) {
            upsertSetting(KEY_GAMIFICATION_ENABLED, String.valueOf(request.getGamificationEnabled()), CAT_PLATFORM,
                    "Global gamification feature toggle", actor);
        }
        if (request.getAdditionalSettings() != null) {
            for (Map.Entry<String, String> entry : request.getAdditionalSettings().entrySet()) {
                if (entry.getKey() != null && !entry.getKey().isBlank() && entry.getValue() != null) {
                    upsertSetting(entry.getKey().trim(), entry.getValue(), CAT_PLATFORM, null, actor);
                }
            }
        }

        if (adminAuditService != null) {
            adminAuditService.recordLog(actor, "PLATFORM_SETTINGS_UPDATED", "SETTINGS", CAT_PLATFORM,
                    "Platform Settings", "Updated platform-wide settings", null, null, null);
        }
        return getPlatformSettings();
    }

    // =========================================================================
    // ADM-048: Third-Party Integrations
    // =========================================================================

    @Transactional(readOnly = true)
    public List<IntegrationConfigResponse> listIntegrations() {
        Map<String, IntegrationConfig> existing = new LinkedHashMap<>();
        for (IntegrationConfig cfg : integrationRepository.findAll()) {
            existing.put(cfg.getIntegrationType().toUpperCase(Locale.ROOT), cfg);
        }
        List<IntegrationConfigResponse> result = new ArrayList<>();
        for (String type : List.of("PAYMENT_GATEWAY", "CDN_STORAGE", "AI_SERVICE")) {
            IntegrationConfig cfg = existing.get(type);
            if (cfg != null) {
                result.add(toIntegrationResponse(cfg));
            } else {
                result.add(new IntegrationConfigResponse(type, defaultProvider(type), true, null,
                        null, null, "DEFAULT_ENV", null, null));
            }
        }
        return result;
    }

    @Transactional
    public IntegrationConfigResponse upsertIntegration(User actor, String integrationType, IntegrationConfigRequest request) {
        String normalizedType = normalizeIntegrationType(integrationType);
        if (request == null || request.getProviderName() == null || request.getProviderName().isBlank()) {
            throw new IllegalArgumentException("providerName is required");
        }

        IntegrationConfig cfg = integrationRepository.findByIntegrationType(normalizedType)
                .orElseGet(() -> new IntegrationConfig(normalizedType, request.getProviderName().trim(),
                        true, null, null, null, "CONFIGURED", actor));

        String prevState = "provider=" + cfg.getProviderName() + ", enabled=" + cfg.isEnabled();
        cfg.setProviderName(request.getProviderName().trim());
        if (request.getEnabled() != null) {
            cfg.setEnabled(request.getEnabled());
        }
        if (request.getEndpointUrl() != null) {
            String trimmedEndpoint = request.getEndpointUrl().trim();
            if (!trimmedEndpoint.isEmpty()) {
                URI parsed = parseSafeExternalHttpUri(trimmedEndpoint);
                if (parsed == null) {
                    throw new IllegalArgumentException("Endpoint URL must be a valid public http/https URL");
                }
            }
            cfg.setEndpointUrl(trimmedEndpoint);
        }
        if (request.getConfigJson() != null) {
            cfg.setConfigJson(request.getConfigJson());
        }
        if (request.getApiKey() != null && !request.getApiKey().isBlank()) {
            cfg.setMaskedApiKey(maskSecret(request.getApiKey().trim()));
        }
        cfg.setStatus(cfg.isEnabled() ? "CONFIGURED" : "DISABLED");
        cfg.setUpdatedBy(actor);
        IntegrationConfig saved = integrationRepository.save(cfg);

        if (adminAuditService != null) {
            adminAuditService.recordLog(actor, "INTEGRATION_UPDATED", "INTEGRATION", normalizedType,
                    saved.getProviderName(), "Updated third-party integration configuration",
                    prevState, "provider=" + saved.getProviderName() + ", enabled=" + saved.isEnabled(), null);
        }
        return toIntegrationResponse(saved);
    }

    @Transactional
    public IntegrationConfigResponse checkIntegrationHealth(User actor, String integrationType) {
        String normalizedType = normalizeIntegrationType(integrationType);
        IntegrationConfig cfg = integrationRepository.findByIntegrationType(normalizedType)
                .orElseGet(() -> new IntegrationConfig(normalizedType, defaultProvider(normalizedType),
                        true, null, null, null, "CONFIGURED", actor));

        String status;
        if (!cfg.isEnabled()) {
            status = "DISABLED";
        } else if (cfg.getEndpointUrl() != null && !cfg.getEndpointUrl().isBlank()) {
            URI safeUri = parseSafeExternalHttpUri(cfg.getEndpointUrl().trim());
            if (safeUri == null) {
                status = "INVALID_ENDPOINT";
            } else {
                status = probeHttpEndpoint(safeUri);
            }
        } else {
            status = "HEALTHY";
        }

        cfg.setStatus(status);
        cfg.setLastCheckedAt(LocalDateTime.now());
        cfg.setUpdatedBy(actor);
        IntegrationConfig saved = integrationRepository.save(cfg);

        if (adminAuditService != null) {
            adminAuditService.recordLog(actor, "INTEGRATION_HEALTH_CHECKED", "INTEGRATION", normalizedType,
                    saved.getProviderName(), "Health check status: " + status, null, status, null);
        }
        return toIntegrationResponse(saved);
    }

    // =========================================================================
    // ADM-034: Data-Retention & Privacy Compliance
    // =========================================================================

    @Transactional(readOnly = true)
    public PrivacyComplianceResponse getPrivacyCompliance() {
        List<PlatformSetting> settings = settingRepository.findByCategoryOrderBySettingKeyAsc(CAT_COMPLIANCE);
        Map<String, String> map = new HashMap<>();
        LocalDateTime latest = null;
        for (PlatformSetting s : settings) {
            map.put(s.getSettingKey(), s.getSettingValue());
            if (latest == null || (s.getUpdatedAt() != null && s.getUpdatedAt().isAfter(latest))) {
                latest = s.getUpdatedAt();
            }
        }
        return new PrivacyComplianceResponse(
                parsePositiveInt(map.get(KEY_RET_USER_DAYS), 1825),
                parsePositiveInt(map.get(KEY_RET_PURGE_DAYS), 90),
                parsePositiveInt(map.get(KEY_RET_EXAM_LOG_DAYS), 365),
                parsePositiveInt(map.get(KEY_RET_AUDIT_DAYS), 730),
                Boolean.parseBoolean(map.getOrDefault(KEY_PRIV_CONSENT, "true")),
                Boolean.parseBoolean(map.getOrDefault(KEY_PRIV_AUTO_ANON, "true")),
                latest
        );
    }

    @Transactional
    public PrivacyComplianceResponse updatePrivacyCompliance(User actor, PrivacyComplianceRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Privacy compliance request is required");
        }
        if (request.getUserAccountRetentionDays() != null) {
            validatePositiveDays("userAccountRetentionDays", request.getUserAccountRetentionDays());
            upsertSetting(KEY_RET_USER_DAYS, String.valueOf(request.getUserAccountRetentionDays()), CAT_COMPLIANCE,
                    "Active/inactive user account retention days", actor);
        }
        if (request.getDeletedUserPurgeDays() != null) {
            validatePositiveDays("deletedUserPurgeDays", request.getDeletedUserPurgeDays());
            upsertSetting(KEY_RET_PURGE_DAYS, String.valueOf(request.getDeletedUserPurgeDays()), CAT_COMPLIANCE,
                    "Retention days before soft-deleted records purge", actor);
        }
        if (request.getExamMonitoringLogRetentionDays() != null) {
            validatePositiveDays("examMonitoringLogRetentionDays", request.getExamMonitoringLogRetentionDays());
            upsertSetting(KEY_RET_EXAM_LOG_DAYS, String.valueOf(request.getExamMonitoringLogRetentionDays()), CAT_COMPLIANCE,
                    "Exam proctoring/monitoring log retention days", actor);
        }
        if (request.getAuditLogRetentionDays() != null) {
            validatePositiveDays("auditLogRetentionDays", request.getAuditLogRetentionDays());
            upsertSetting(KEY_RET_AUDIT_DAYS, String.valueOf(request.getAuditLogRetentionDays()), CAT_COMPLIANCE,
                    "Administrative audit log retention days (min 365 per NFR-19)", actor);
        }
        if (request.getRequireExplicitConsent() != null) {
            upsertSetting(KEY_PRIV_CONSENT, String.valueOf(request.getRequireExplicitConsent()), CAT_COMPLIANCE,
                    "Require explicit privacy consent", actor);
        }
        if (request.getAutoAnonymizeOnDelete() != null) {
            upsertSetting(KEY_PRIV_AUTO_ANON, String.valueOf(request.getAutoAnonymizeOnDelete()), CAT_COMPLIANCE,
                    "Auto-anonymize user PII on deletion", actor);
        }

        if (adminAuditService != null) {
            adminAuditService.recordLog(actor, "PRIVACY_COMPLIANCE_UPDATED", "COMPLIANCE", CAT_COMPLIANCE,
                    "Privacy & Retention Policy", "Updated data-retention and privacy settings", null, null, null);
        }
        return getPrivacyCompliance();
    }

    @Transactional
    public UserDataExportResponse exportUserData(User actor, Integer userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found with id: " + userId));
        long enrollments = enrollmentRepository != null ? enrollmentRepository.findByStudentId(userId).size() : 0L;
        long payments = paymentRepository != null ? paymentRepository.findByStudentIdOrderByCreatedAtDesc(userId).size() : 0L;

        if (adminAuditService != null) {
            adminAuditService.recordLog(actor, "PRIVACY_DATA_EXPORTED", "USER", String.valueOf(userId),
                    user.getName(), "Exported user data subject summary", null, null, null);
        }
        return new UserDataExportResponse(
                user.getId(),
                user.getName(),
                user.getEmail(),
                user.getPhoneNumber(),
                user.getRole(),
                user.getAccountStatus(),
                user.isDeleted(),
                user.getCreatedAt(),
                enrollments,
                payments,
                LocalDateTime.now()
        );
    }

    @Transactional
    public ApiResponse anonymizeUserForCompliance(User actor, Integer userId) {
        if (adminService == null) {
            throw new IllegalStateException("AdminService is not configured");
        }
        adminService.deleteUser(userId);
        return new ApiResponse(true, "User account " + userId + " anonymized and soft-deleted for privacy compliance");
    }

    /**
     * Enforces configured data-retention policies nightly:
     * - Purges exam monitoring logs older than retention.exam_monitoring_log_days
     * - Purges admin audit logs older than max(365, retention.audit_log_days) per NFR-19
     * - Scrubs PII on soft-deleted user records older than retention.deleted_user_purge_days
     */
    @Scheduled(cron = "0 30 2 * * *")
    @Transactional
    public int enforceRetentionPolicies() {
        PrivacyComplianceResponse policy = getPrivacyCompliance();
        LocalDateTime now = LocalDateTime.now();
        int purgedCount = 0;

        if (examMonitoringLogRepository != null) {
            LocalDateTime examCutoff = now.minusDays(Math.max(1, policy.getExamMonitoringLogRetentionDays()));
            purgedCount += examMonitoringLogRepository.deleteByEventTimestampBefore(examCutoff);
        }

        if (adminAuditLogRepository != null) {
            int auditDays = Math.max(365, policy.getAuditLogRetentionDays());
            LocalDateTime auditCutoff = now.minusDays(auditDays);
            purgedCount += adminAuditLogRepository.deleteByCreatedAtBefore(auditCutoff);
        }

        if (policy.isAutoAnonymizeOnDelete() && userRepository != null) {
            LocalDateTime userCutoff = now.minusDays(Math.max(1, policy.getDeletedUserPurgeDays()));
            List<User> staleDeletedUsers = userRepository.findSoftDeletedBefore(userCutoff);
            for (User u : staleDeletedUsers) {
                if (u.getEmail() != null && !u.getEmail().startsWith("deleted_")) {
                    u.setName("Deleted User");
                    u.setEmail("deleted_" + u.getId() + "@anonymized.invalid");
                    u.setPhoneNumber(null);
                    u.setPhoneVerified(false);
                    userRepository.save(u);
                    purgedCount++;
                }
            }
        }

        if (purgedCount > 0 && adminAuditService != null) {
            adminAuditService.recordLog(null, "RETENTION_POLICY_EXECUTED", "COMPLIANCE", CAT_COMPLIANCE,
                    "Data Retention Policy", "Enforced retention rules; affected records=" + purgedCount, null, String.valueOf(purgedCount), null);
        }
        return purgedCount;
    }

    // =========================================================================
    // Helpers
    // =========================================================================

    /** Parses and validates an external HTTP/HTTPS URI, blocking loopback, link-local, metadata, and private IPs. */
    protected URI parseSafeExternalHttpUri(String rawUrl) {
        if (rawUrl == null || rawUrl.isBlank()) {
            return null;
        }
        try {
            URI uri = URI.create(rawUrl.trim());
            String scheme = uri.getScheme();
            if (scheme == null || (!"http".equalsIgnoreCase(scheme) && !"https".equalsIgnoreCase(scheme))) {
                return null;
            }
            if (uri.getUserInfo() != null && !uri.getUserInfo().isBlank()) {
                return null;
            }
            String host = uri.getHost();
            if (host == null || host.isBlank()) {
                return null;
            }
            String lowerHost = host.toLowerCase(Locale.ROOT);
            if ("localhost".equals(lowerHost) || lowerHost.endsWith(".local") || lowerHost.endsWith(".internal")) {
                return null;
            }
            InetAddress[] addresses = resolveHostAddresses(host);
            for (InetAddress addr : addresses) {
                if (isDisallowedAddress(addr)) {
                    return null;
                }
            }
            return uri;
        } catch (IllegalArgumentException e) {
            return null;
        } catch (Exception e) {
            // Unresolvable DNS host still fails probe rather than passing private IP checks,
            // except numeric private literals caught by InetAddress.
            try {
                URI uri = URI.create(rawUrl.trim());
                String host = uri.getHost();
                if (host != null && isNumericDisallowedLiteral(host)) {
                    return null;
                }
                return uri;
            } catch (Exception ignored) {
                return null;
            }
        }
    }

    protected InetAddress[] resolveHostAddresses(String host) throws Exception {
        return InetAddress.getAllByName(host);
    }

    private boolean isNumericDisallowedLiteral(String host) {
        String h = host.replaceAll("^\\[|\\]$", "").toLowerCase(Locale.ROOT);
        return h.equals("::1") || h.equals("0.0.0.0") || h.startsWith("127.") || h.startsWith("169.254.")
                || h.startsWith("10.") || h.startsWith("192.168.") || h.startsWith("fc") || h.startsWith("fd")
                || h.startsWith("fe80:");
    }

    private boolean isDisallowedAddress(InetAddress addr) {
        if (addr.isAnyLocalAddress() || addr.isLoopbackAddress() || addr.isLinkLocalAddress()
                || addr.isSiteLocalAddress() || addr.isMulticastAddress()) {
            return true;
        }
        byte[] raw = addr.getAddress();
        if (raw.length == 4) {
            int b0 = raw[0] & 0xFF;
            int b1 = raw[1] & 0xFF;
            // Carrier-grade NAT 100.64.0.0/10
            if (b0 == 100 && b1 >= 64 && b1 <= 127) {
                return true;
            }
        } else if (raw.length == 16) {
            int first = raw[0] & 0xFF;
            // Unique local IPv6 fc00::/7
            if ((first & 0xFE) == 0xFC) {
                return true;
            }
        }
        return false;
    }

    protected String probeHttpEndpoint(URI uri) {
        try {
            HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(2))
                    .followRedirects(HttpClient.Redirect.NEVER)
                    .build();
            HttpRequest req = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(2))
                    .method("HEAD", HttpRequest.BodyPublishers.noBody())
                    .build();
            HttpResponse<Void> resp = client.send(req, HttpResponse.BodyHandlers.discarding());
            return resp.statusCode() < 500 ? "HEALTHY" : "UNREACHABLE";
        } catch (Exception e) {
            return "UNREACHABLE";
        }
    }

    private void upsertSetting(String key, String value, String category, String description, User actor) {
        PlatformSetting setting = settingRepository.findBySettingKey(key)
                .orElseGet(() -> new PlatformSetting(key, value, category, description, actor));
        setting.setSettingValue(value);
        setting.setCategory(category);
        if (description != null) {
            setting.setDescription(description);
        }
        setting.setUpdatedBy(actor);
        settingRepository.save(setting);
    }

    private String normalizeIntegrationType(String type) {
        if (type == null || type.isBlank()) {
            throw new IllegalArgumentException("Integration type is required");
        }
        String normalized = type.trim().toUpperCase(Locale.ROOT).replace("-", "_");
        if (!ALLOWED_INTEGRATION_TYPES.contains(normalized)) {
            throw new IllegalArgumentException("Unsupported integration type '" + type
                    + "'. Allowed: PAYMENT_GATEWAY, CDN_STORAGE, AI_SERVICE");
        }
        return normalized;
    }

    private String defaultProvider(String type) {
        return switch (type) {
            case "PAYMENT_GATEWAY" -> "RAZORPAY_SIMULATED";
            case "CDN_STORAGE" -> "LOCAL_PRESIGNED";
            case "AI_SERVICE" -> "PYTHON_FASTAPI_LLM";
            default -> "UNKNOWN";
        };
    }

    private String maskSecret(String raw) {
        if (raw.length() <= 4) {
            return "****";
        }
        return "****" + raw.substring(raw.length() - 4);
    }

    private int parsePositiveInt(String val, int fallback) {
        if (val == null || val.isBlank()) {
            return fallback;
        }
        try {
            int parsed = Integer.parseInt(val.trim());
            return parsed > 0 ? parsed : fallback;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private void validatePositiveDays(String field, Integer value) {
        if (value == null || value < 1) {
            throw new IllegalArgumentException(field + " must be at least 1 day");
        }
    }

    private IntegrationConfigResponse toIntegrationResponse(IntegrationConfig cfg) {
        return new IntegrationConfigResponse(
                cfg.getIntegrationType(),
                cfg.getProviderName(),
                cfg.isEnabled(),
                cfg.getEndpointUrl(),
                cfg.getMaskedApiKey(),
                cfg.getConfigJson(),
                cfg.getStatus(),
                cfg.getLastCheckedAt(),
                cfg.getUpdatedAt()
        );
    }
}
