package cache;

import core.PackageId;
import vuln.OsvVulnerabilityEngine.VulnerabilityCache;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Duration;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * File-backed (or in-memory for tests) H2 embedded metadata cache storing raw OSV JSON
 * responses and resolved SPDX license declarations between runs (FR-3.1, FR-4.2, NFR-1, NFR-4).
 */
public class H2MetadataCache implements VulnerabilityCache {

    private static final String DEFAULT_USER = "sa";
    private static final String DEFAULT_PASSWORD = "";
    private static final Duration DEFAULT_TTL = Duration.ofHours(24);

    private static final String CREATE_OSV_TABLE_SQL = """
            CREATE TABLE IF NOT EXISTS osv_cache (
                ecosystem VARCHAR(64) NOT NULL,
                package_name VARCHAR(255) NOT NULL,
                package_version VARCHAR(128) NOT NULL,
                payload_json CLOB NOT NULL,
                cached_at_epoch_ms BIGINT NOT NULL,
                PRIMARY KEY (ecosystem, package_name, package_version)
            )
            """;

    private static final String CREATE_LICENSE_TABLE_SQL = """
            CREATE TABLE IF NOT EXISTS license_cache (
                ecosystem VARCHAR(64) NOT NULL,
                package_name VARCHAR(255) NOT NULL,
                package_version VARCHAR(128) NOT NULL,
                spdx_expression VARCHAR(255) NOT NULL,
                cached_at_epoch_ms BIGINT NOT NULL,
                PRIMARY KEY (ecosystem, package_name, package_version)
            )
            """;

    private static final String SELECT_OSV_SQL = """
            SELECT payload_json, cached_at_epoch_ms
            FROM osv_cache
            WHERE ecosystem = ? AND package_name = ? AND package_version = ?
            """;

    private static final String UPSERT_OSV_SQL = """
            MERGE INTO osv_cache (ecosystem, package_name, package_version, payload_json, cached_at_epoch_ms)
            KEY (ecosystem, package_name, package_version)
            VALUES (?, ?, ?, ?, ?)
            """;

    private static final String SELECT_LICENSE_SQL = """
            SELECT spdx_expression, cached_at_epoch_ms
            FROM license_cache
            WHERE ecosystem = ? AND package_name = ? AND package_version = ?
            """;

    private static final String UPSERT_LICENSE_SQL = """
            MERGE INTO license_cache (ecosystem, package_name, package_version, spdx_expression, cached_at_epoch_ms)
            KEY (ecosystem, package_name, package_version)
            VALUES (?, ?, ?, ?, ?)
            """;

    private final String jdbcUrl;
    private final Duration ttl;
    private final Clock clock;

    /**
     * Production constructor creating a file-backed H2 database with a 24-hour TTL.
     */
    public H2MetadataCache(Path dbFilePath) {
        this(
                fileDatabaseUrl(dbFilePath),
                DEFAULT_TTL,
                Clock.systemUTC()
        );
    }

    /**
     * Flexible constructor supporting in-memory JDBC URLs and deterministic clocks in tests.
     */
    public H2MetadataCache(String jdbcUrl, Duration ttl, Clock clock) {
        this.jdbcUrl = Objects.requireNonNull(jdbcUrl, "jdbcUrl must not be null");
        this.ttl = Objects.requireNonNull(ttl, "ttl must not be null");
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
        if (ttl.isNegative()) {
            throw new IllegalArgumentException("ttl must not be negative");
        }
        initSchema();
    }

    private static String fileDatabaseUrl(Path path) {
        String normalized = Objects.requireNonNull(path, "dbFilePath must not be null")
                .toAbsolutePath().normalize().toString();
        if (normalized.indexOf(';') >= 0) {
            throw new IllegalArgumentException("The cache path must not contain semicolons.");
        }
        return "jdbc:h2:file:" + normalized;
    }

    private void initSchema() {
        try (Connection conn = openConnection(); Statement stmt = conn.createStatement()) {
            stmt.execute(CREATE_OSV_TABLE_SQL);
            stmt.execute(CREATE_LICENSE_TABLE_SQL);
        } catch (SQLException e) {
            throw new CacheException("Failed to initialize H2 metadata cache schema", e);
        }
    }

    @Override
    public Optional<String> findValidPayload(PackageId pkg) {
        Objects.requireNonNull(pkg, "PackageId must not be null");
        return queryValidEntry(SELECT_OSV_SQL, pkg);
    }

    @Override
    public void savePayload(PackageId pkg, String rawOsvJson) {
        Objects.requireNonNull(pkg, "PackageId must not be null");
        Objects.requireNonNull(rawOsvJson, "rawOsvJson must not be null");
        upsertEntry(UPSERT_OSV_SQL, pkg, rawOsvJson);
    }

    public Optional<String> getLicense(PackageId pkg) {
        Objects.requireNonNull(pkg, "PackageId must not be null");
        return queryValidEntry(SELECT_LICENSE_SQL, pkg);
    }

    public void putLicense(PackageId pkg, String spdxExpression) {
        Objects.requireNonNull(pkg, "PackageId must not be null");
        Objects.requireNonNull(spdxExpression, "spdxExpression must not be null");
        upsertEntry(UPSERT_LICENSE_SQL, pkg, spdxExpression.trim());
    }

    private Optional<String> queryValidEntry(String sql, PackageId pkg) {
        try (Connection conn = openConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            Optional<String> value = queryEntry(ps, pkg, pkg.normalizedName());
            String legacyName = normalizeKeyPart(pkg.name());
            if (value.isEmpty() && "pypi".equalsIgnoreCase(pkg.ecosystem()) && !legacyName.equals(pkg.normalizedName())) {
                return queryEntry(ps, pkg, legacyName);
            }
            return value;
        } catch (SQLException e) {
            throw new CacheException("Failed to query H2 cache for " + pkg.getFullName(), e);
        }
    }

    private Optional<String> queryEntry(PreparedStatement ps, PackageId pkg, String name) throws SQLException {
        bindKey(ps, pkg, name);
        try (ResultSet rs = ps.executeQuery()) {
            if (!rs.next() || isExpired(rs.getLong(2))) {
                return Optional.empty();
            }
            return Optional.ofNullable(rs.getString(1));
        }
    }

    private void upsertEntry(String sql, PackageId pkg, String value) {
        try (Connection conn = openConnection(); PreparedStatement ps = conn.prepareStatement(sql)) {
            bindKey(ps, pkg, pkg.normalizedName());
            ps.setString(4, value);
            ps.setLong(5, clock.millis());
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new CacheException("Failed to write H2 cache for " + pkg.getFullName(), e);
        }
    }

    private void bindKey(PreparedStatement ps, PackageId pkg, String name) throws SQLException {
        ps.setString(1, normalizeKeyPart(pkg.ecosystem()));
        ps.setString(2, name);
        ps.setString(3, pkg.version().trim());
    }

    private String normalizeKeyPart(String raw) {
        return raw.trim().toLowerCase(Locale.ROOT);
    }

    private boolean isExpired(long cachedAtMs) {
        long ageMs = clock.millis() - cachedAtMs;
        return ageMs < 0 || ageMs > ttl.toMillis();
    }

    private Connection openConnection() throws SQLException {
        return DriverManager.getConnection(jdbcUrl, DEFAULT_USER, DEFAULT_PASSWORD);
    }

    public static class CacheException extends RuntimeException {
        public CacheException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
