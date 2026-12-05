package license;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import cache.H2MetadataCache;
import core.Finding;
import core.PackageId;
import license.LicenseEngine.DistributionMode;

import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpdxLicenseEngineTest {

    @Test
    void evaluate_allowsMitAndBlocksGplForProprietaryBinary(@TempDir Path tempDir) {
        H2MetadataCache cache = new H2MetadataCache(tempDir.resolve("lic-db"));
        SpdxLicenseEngine engine = new SpdxLicenseEngine(cache, pkg -> Optional.empty());

        PackageId mitPkg = new PackageId("npm", "lodash", "4.17.21");
        PackageId gplPkg = new PackageId("npm", "gpl-lib", "1.0.0");

        List<Finding> mitFindings = engine.evaluate(
                mitPkg, Optional.of("MIT"), DistributionMode.DISTRIBUTED_BINARY, "LicenseRef-Proprietary", true);
        assertTrue(mitFindings.isEmpty());

        List<Finding> gplFindings = engine.evaluate(
                gplPkg, Optional.of("GPL-3.0"), DistributionMode.DISTRIBUTED_BINARY, "LicenseRef-Proprietary", true);
        assertEquals(1, gplFindings.size());
        assertEquals("LICENSE", gplFindings.get(0).category());
        assertEquals("HIGH", gplFindings.get(0).severity());
    }

    @Test
    void evaluate_handlesCompoundSpdxExpressionsAndNetworkMode(@TempDir Path tempDir) {
        H2MetadataCache cache = new H2MetadataCache(tempDir.resolve("spdx-db"));
        SpdxLicenseEngine engine = new SpdxLicenseEngine(cache, pkg -> Optional.empty());
        PackageId pkg = new PackageId("npm", "dual-lib", "2.0.0");

        // OR: compatible if at least one option is permissive
        assertTrue(engine.evaluate(
                pkg, Optional.of("(MIT OR GPL-3.0)"), DistributionMode.DISTRIBUTED_BINARY, "LicenseRef-Proprietary", true).isEmpty());

        // AND: incompatible if any conjunct is strong copyleft
        assertEquals(1, engine.evaluate(
                pkg, Optional.of("MIT AND GPL-3.0"), DistributionMode.DISTRIBUTED_BINARY, "LicenseRef-Proprietary", true).size());

        // WITH Classpath exception: allowed
        assertTrue(engine.evaluate(
                pkg, Optional.of("GPL-2.0-only WITH Classpath-exception-2.0"), DistributionMode.DISTRIBUTED_BINARY, "LicenseRef-Proprietary", true).isEmpty());

        // NETWORK_SERVICE: AGPL-3.0 is blocked while GPL-3.0 is allowed
        assertEquals(1, engine.evaluate(
                pkg, Optional.of("AGPL-3.0"), DistributionMode.NETWORK_SERVICE, "LicenseRef-Proprietary", true).size());
        assertTrue(engine.evaluate(
                pkg, Optional.of("GPL-3.0"), DistributionMode.NETWORK_SERVICE, "LicenseRef-Proprietary", true).isEmpty());
    }

    @Test
    void evaluate_offlineMissProducesUnknownWithZeroNetworkCallsAndCachesOnlineFetch(@TempDir Path tempDir) {
        H2MetadataCache cache = new H2MetadataCache(tempDir.resolve("offline-db"));
        AtomicInteger remoteCalls = new AtomicInteger(0);
        SpdxLicenseEngine engine = new SpdxLicenseEngine(cache, pkg -> {
            remoteCalls.incrementAndGet();
            return Optional.of("Apache-2.0");
        });

        PackageId pkg = new PackageId("npm", "mystery-pkg", "1.0.0");

        // Offline miss: zero network calls, produces UNKNOWN finding
        List<Finding> offlineFindings = engine.evaluate(
                pkg, Optional.empty(), DistributionMode.DISTRIBUTED_BINARY, "LicenseRef-Proprietary", true);
        assertEquals(0, remoteCalls.get());
        assertEquals(1, offlineFindings.size());
        assertTrue(offlineFindings.get(0).id().startsWith("LIC-UNKNOWN-"));

        // Online fetch populates H2 cache
        List<Finding> onlineFindings = engine.evaluate(
                pkg, Optional.empty(), DistributionMode.DISTRIBUTED_BINARY, "LicenseRef-Proprietary", false);
        assertTrue(onlineFindings.isEmpty());
        assertEquals(1, remoteCalls.get());
        assertEquals(Optional.of("Apache-2.0"), cache.getLicense(pkg));

        // Subsequent offline run hits cache with zero extra calls
        List<Finding> cachedOffline = engine.evaluate(
                pkg, Optional.empty(), DistributionMode.DISTRIBUTED_BINARY, "LicenseRef-Proprietary", true);
        assertTrue(cachedOffline.isEmpty());
        assertEquals(1, remoteCalls.get());
    }

    @Test
    void evaluate_coversInternalModeEdgeExpressionsAndUnknownInputs(@TempDir Path tempDir) {
        H2MetadataCache cache = new H2MetadataCache(tempDir.resolve("edge-db"));
        SpdxLicenseEngine engine = new SpdxLicenseEngine(cache, pkg -> Optional.of("   "));
        PackageId pkg = new PackageId("npm", "edge-lib", "1.0.0");

        // INTERNAL dağıtım modunda GPL-3.0 dağıtılmadığı için uyumlu sayılır
        assertTrue(engine.evaluate(
                pkg, Optional.of("GPL-3.0"), DistributionMode.INTERNAL, "LicenseRef-Proprietary", true).isEmpty());

        // Proje lisansı zaten GPL-3.0 ise copyleft veya aynı lisans uyumludur
        assertTrue(engine.evaluate(
                pkg, Optional.of("GPL-3.0"), DistributionMode.DISTRIBUTED_BINARY, "GPL-3.0", true).isEmpty());
        assertTrue(engine.evaluate(
                pkg, Optional.of("LGPL-3.0"), DistributionMode.DISTRIBUTED_BINARY, "GPL-3.0", true).isEmpty());

        // Muafiyet listesinde olmayan WITH istisnası temel lisansa (GPL-3.0) düşüp engellenir
        assertEquals(1, engine.evaluate(
                pkg, Optional.of("GPL-3.0 WITH Custom-Exception"), DistributionMode.DISTRIBUTED_BINARY, "LicenseRef-Proprietary", true).size());

        // Ayrı parantez grupları ve çift dış parantez
        assertTrue(engine.evaluate(
                pkg, Optional.of("(MIT) AND (Apache-2.0)"), DistributionMode.DISTRIBUTED_BINARY, "LicenseRef-Proprietary", true).isEmpty());
        assertTrue(engine.evaluate(
                pkg, Optional.of("((MIT))"), DistributionMode.DISTRIBUTED_BINARY, "LicenseRef-Proprietary", true).isEmpty());

        // Doğrudan UNKNOWN değeri ve null Optional + boş dönen fetcher -> LIC-UNKNOWN
        assertEquals(1, engine.evaluate(
                pkg, Optional.of("UNKNOWN"), DistributionMode.DISTRIBUTED_BINARY, "LicenseRef-Proprietary", true).size());
        List<Finding> blankFetch = engine.evaluate(
                pkg, null, DistributionMode.DISTRIBUTED_BINARY, "LicenseRef-Proprietary", false);
        assertEquals(1, blankFetch.size());
        assertTrue(blankFetch.get(0).id().startsWith("LIC-UNKNOWN-"));
    }

    @Test
    void defaultFetcher_returnsUnknownForMavenWithoutNetwork(@TempDir Path tempDir) {
        H2MetadataCache cache = new H2MetadataCache(tempDir.resolve("default-fetcher-db"));
        SpdxLicenseEngine engine = new SpdxLicenseEngine(cache);
        PackageId mavenPkg = new PackageId("Maven", "org.example:demo", "1.0.0");

        // Maven ekosistemi varsayılan fetcher içinde ağ isteği yapmadan Optional.empty() döner
        List<Finding> findings = engine.evaluate(
                mavenPkg, Optional.empty(), DistributionMode.DISTRIBUTED_BINARY, "LicenseRef-Proprietary", false);
        assertEquals(1, findings.size());
        assertTrue(findings.get(0).id().startsWith("LIC-UNKNOWN-"));
    }
    @Test
    void invalidOrUnverifiedLicensesNeedReviewAndExceptionsUseExactPairs(@TempDir Path tempDir) {
        H2MetadataCache cache = new H2MetadataCache(tempDir.resolve("license-review"));
        var engine = new SpdxLicenseEngine(cache, pkg -> Optional.empty());
        var pkg = new PackageId("npm", "demo", "1.0.0");
        String project = "LicenseRef-Proprietary";
        var mode = DistributionMode.DISTRIBUTED_BINARY;

        for (String expression : List.of("(MIT", "Made-Up-License", "MIT OR", "MIT WITH Unknown-Exception")) {
            var findings = engine.evaluate(pkg, Optional.of(expression), mode, project, true);
            assertEquals("LIC-REVIEW-demo", findings.getFirst().id());
        }
        assertEquals("HIGH",
                engine.evaluate(pkg, Optional.of("GPL-3.0 WITH Classpath-exception-2.0"), mode, project, true)
                        .getFirst().severity());
        assertEquals("HIGH", engine.evaluate(pkg, Optional.of("GPL-3.0+"), mode, project, true).getFirst().severity());
        assertTrue(engine.evaluate(pkg, Optional.of("MIT OR BSD-3-Clause AND GPL-3.0"), mode, project, true).isEmpty());
    }

}