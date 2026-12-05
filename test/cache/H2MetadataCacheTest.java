package cache;

import org.junit.jupiter.api.Test;
import core.PackageId;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.assertThrows;

class H2MetadataCacheTest {

    private static String uniqueMemUrl() {
        return "jdbc:h2:mem:yztr_test_" + UUID.randomUUID().toString().replace('-', '_') + ";DB_CLOSE_DELAY=-1";
    }

    @Test
    void findValidPayload_returnsEmptyOnCacheMiss() {
        H2MetadataCache cache = new H2MetadataCache(uniqueMemUrl(), Duration.ofHours(1), Clock.systemUTC());
        PackageId pkg = new PackageId("npm", "cross-spawn", "7.0.3");

        assertTrue(cache.findValidPayload(pkg).isEmpty());
    }

    @Test
    void saveAndFindValidPayload_returnsStoredJsonAndOverwritesOnUpsert() {
        H2MetadataCache cache = new H2MetadataCache(uniqueMemUrl(), Duration.ofHours(1), Clock.systemUTC());
        PackageId pkg = new PackageId("npm", "cross-spawn", "7.0.3");

        cache.savePayload(pkg, "{\"vulns\":[]}");
        assertEquals(Optional.of("{\"vulns\":[]}"), cache.findValidPayload(pkg));

        cache.savePayload(new PackageId("NPM", "Cross-Spawn", "7.0.3"), "{\"vulns\":[{\"id\":\"CVE-2024-21538\"}]}");
        assertEquals(Optional.of("{\"vulns\":[{\"id\":\"CVE-2024-21538\"}]}"), cache.findValidPayload(pkg));
    }

    @Test
    void findValidPayload_returnsEmptyWhenTtlExpired() {
        Instant t0 = Instant.parse("2026-11-28T10:00:00Z");
        AtomicReference<Instant> current = new AtomicReference<>(t0);
        Clock mutableClock = new Clock() {
            @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override public Instant instant() { return current.get(); }
        };

        H2MetadataCache cache = new H2MetadataCache(uniqueMemUrl(), Duration.ofMinutes(30), mutableClock);
        PackageId pkg = new PackageId("PyPI", "requests", "2.31.0");

        cache.savePayload(pkg, "{\"vulns\":[]}");
        current.set(t0.plus(Duration.ofMinutes(20)));
        assertTrue(cache.findValidPayload(pkg).isPresent());

        current.set(t0.plus(Duration.ofMinutes(31)));
        assertTrue(cache.findValidPayload(pkg).isEmpty());
    }

    @Test
    void putAndGetLicense_storesAndRetrievesSpdxExpression() {
        H2MetadataCache cache = new H2MetadataCache(uniqueMemUrl(), Duration.ofHours(1), Clock.systemUTC());
        PackageId pkg = new PackageId("npm", "lodash", "4.17.21");

        cache.putLicense(pkg, "MIT");
        assertEquals(Optional.of("MIT"), cache.getLicense(pkg));
    }
    
    @Test
    void constructor_rejectsNegativeTtl() {
        assertThrows(IllegalArgumentException.class,
                () -> new H2MetadataCache(uniqueMemUrl(), Duration.ofSeconds(-1), Clock.systemUTC()));
    }

    @Test
    void fileBackedConstructor_persistsDataAndHandlesLicenseMiss(@TempDir Path tempDir) {
        Path dbFile = tempDir.resolve("yztr-cache");
        PackageId pkg = new PackageId("npm", "cross-spawn", "7.0.3");

        H2MetadataCache writer = new H2MetadataCache(dbFile);
        assertTrue(writer.getLicense(pkg).isEmpty());
        writer.savePayload(pkg, "{\"vulns\":[]}");
        writer.putLicense(pkg, "MIT");

        H2MetadataCache reader = new H2MetadataCache(dbFile);
        assertEquals(Optional.of("{\"vulns\":[]}"), reader.findValidPayload(pkg));
        assertEquals(Optional.of("MIT"), reader.getLicense(pkg));
    }
    @Test
    void usesCaseSensitiveMavenCoordinatesAndValidatesFileCachePaths(@TempDir Path tempDir) {
        assertThrows(IllegalArgumentException.class, () -> new H2MetadataCache(tempDir.resolve("cache;notes")));
        var cache = new H2MetadataCache(tempDir.resolve("cache"));
        var upper = new PackageId("Maven", "example:Tool", "1.0");
        var lower = new PackageId("Maven", "example:tool", "1.0");
        cache.putLicense(upper, "MIT");
        assertEquals(Optional.of("MIT"), cache.getLicense(upper));
        assertTrue(cache.getLicense(lower).isEmpty());
    }

}
