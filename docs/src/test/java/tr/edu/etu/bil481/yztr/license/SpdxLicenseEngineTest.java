package tr.edu.etu.bil481.yztr.license;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tr.edu.etu.bil481.yztr.cache.H2MetadataCache;
import tr.edu.etu.bil481.yztr.core.Finding;
import tr.edu.etu.bil481.yztr.core.PackageId;
import tr.edu.etu.bil481.yztr.license.LicenseEngine.DistributionMode;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SpdxLicenseEngineTest {

    private H2MetadataCache cache;
    private HttpServer mockRegistry;
    private String baseUrl;
    private AtomicInteger requestCount;
    private ConcurrentHashMap<String, MockResponse> routes;
    private SpdxLicenseEngine engine;

    private record MockResponse(int status, String body) {}

    @BeforeEach
    void setUp() throws IOException {
        String memUrl = "jdbc:h2:mem:yztr_lic_" + UUID.randomUUID().toString().replace('-', '_') + ";DB_CLOSE_DELAY=-1";
        cache = new H2MetadataCache(memUrl, Duration.ofHours(1), Clock.systemUTC());
        requestCount = new AtomicInteger(0);
        routes = new ConcurrentHashMap<>();

        mockRegistry = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        mockRegistry.createContext("/", exchange -> {
            requestCount.incrementAndGet();
            String path = exchange.getRequestURI().getRawPath();
            MockResponse resp = routes.getOrDefault(path, new MockResponse(404, "Not Found"));
            byte[] bytes = resp.body().getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(resp.status(), bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        });
        mockRegistry.start();

        baseUrl = "http://127.0.0.1:" + mockRegistry.getAddress().getPort();
        engine = new SpdxLicenseEngine(cache, HttpClient.newHttpClient(), baseUrl, baseUrl, baseUrl);
    }

    @AfterEach
    void tearDown() {
        if (mockRegistry != null) {
            mockRegistry.stop(0);
        }
    }

    @Test
    void evaluate_mitUnderProprietaryDistributedBinary_returnsZeroFindings() {
        PackageId pkg = new PackageId("npm", "lodash", "4.17.21");
        List<Finding> findings = engine.evaluate(
                pkg, Optional.of("MIT"), DistributionMode.DISTRIBUTED_BINARY, "LicenseRef-Proprietary", true);

        assertTrue(findings.isEmpty());
        assertEquals(0, requestCount.get());
    }

    @Test
    void evaluate_gpl3UnderProprietaryDistributedBinary_returnsHighCopyleftViolation() {
        PackageId pkg = new PackageId("npm", "gpl-lib", "1.0.0");
        List<Finding> findings = engine.evaluate(
                pkg, Optional.of("GPL-3.0"), DistributionMode.DISTRIBUTED_BINARY, "LicenseRef-Proprietary", true);

        assertEquals(1, findings.size());
        Finding finding = findings.get(0);
        assertEquals(SpdxLicenseEngine.CATEGORY_LICENSE, finding.category());
        assertEquals("HIGH", finding.severity());
        assertEquals("LIC-INCOMPATIBLE-GPL-3.0", finding.id());
        assertTrue(finding.message().contains("GPL-3.0"));
    }

    @Test
    void evaluate_agpl3UnderProprietaryDistributedBinary_returnsCriticalViolation() {
        PackageId pkg = new PackageId("pypi", "agpl-pkg", "2.0.0");
        List<Finding> findings = engine.evaluate(
                pkg, Optional.of("AGPL-3.0-only"), DistributionMode.DISTRIBUTED_BINARY, "LicenseRef-Proprietary", true);

        assertEquals(1, findings.size());
        assertEquals("CRITICAL", findings.get(0).severity());
        assertEquals(SpdxLicenseEngine.CATEGORY_LICENSE, findings.get(0).category());
    }

    @Test
    void evaluate_compoundSpdxExpressions_andOrWithParentheses() {
        PackageId pkg = new PackageId("npm", "dual-pkg", "1.2.3");

        // MIT OR GPL-3.0 -> licensee can pick MIT -> 0 findings
        List<Finding> orResult = engine.evaluate(
                pkg, Optional.of("MIT OR GPL-3.0"), DistributionMode.DISTRIBUTED_BINARY, "LicenseRef-Proprietary", true);
        assertTrue(orResult.isEmpty());

        // MIT AND GPL-3.0 -> both apply -> HIGH violation
        List<Finding> andResult = engine.evaluate(
                pkg, Optional.of("MIT AND GPL-3.0"), DistributionMode.DISTRIBUTED_BINARY, "LicenseRef-Proprietary", true);
        assertEquals(1, andResult.size());
        assertEquals("HIGH", andResult.get(0).severity());

        // (Apache-2.0 OR GPL-3.0) AND BSD-3-Clause -> 0 findings
        List<Finding> nestedCompatible = engine.evaluate(
                pkg, Optional.of("(Apache-2.0 OR GPL-3.0) AND BSD-3-Clause"),
                DistributionMode.DISTRIBUTED_BINARY, "LicenseRef-Proprietary", true);
        assertTrue(nestedCompatible.isEmpty());

        // GPL-3.0 OR AGPL-3.0 -> both incompatible -> HIGH (least restrictive of the two)
        List<Finding> bothIncompatibleOr = engine.evaluate(
                pkg, Optional.of("GPL-3.0 OR AGPL-3.0"),
                DistributionMode.DISTRIBUTED_BINARY, "LicenseRef-Proprietary", true);
        assertEquals(1, bothIncompatibleOr.size());
        assertEquals("HIGH", bothIncompatibleOr.get(0).severity());

        // GPL-2.0-only WITH Classpath-exception-2.0 -> linking exception allows dependency -> 0 findings
        List<Finding> withClasspath = engine.evaluate(
                pkg, Optional.of("GPL-2.0-only WITH Classpath-exception-2.0"),
                DistributionMode.DISTRIBUTED_BINARY, "LicenseRef-Proprietary", true);
        assertTrue(withClasspath.isEmpty());

        // Apache-2.0 WITH LLVM-exception -> 0 findings
        List<Finding> withLlvm = engine.evaluate(
                pkg, Optional.of("Apache-2.0 WITH LLVM-exception"),
                DistributionMode.DISTRIBUTED_BINARY, "LicenseRef-Proprietary", true);
        assertTrue(withLlvm.isEmpty());

        // Unknown exception -> MEDIUM review finding
        List<Finding> unknownException = engine.evaluate(
                pkg, Optional.of("MIT WITH Custom-Unknown-Exception"),
                DistributionMode.DISTRIBUTED_BINARY, "LicenseRef-Proprietary", true);
        assertEquals(1, unknownException.size());
        assertEquals("MEDIUM", unknownException.get(0).severity());
        assertEquals("LIC-REVIEW", unknownException.get(0).id());
    }

    @Test
    void evaluate_unrecognizedAndMalformedExpressions_returnReviewFinding() {
        PackageId pkg = new PackageId("npm", "weird-pkg", "0.1.0");

        for (String expr : List.of("Custom-Corp-License", "MIT AND Custom-Unknown", "Custom-Unknown OR GPL-3.0",
                "MIT AND", "(MIT", "MIT )", "MIT WITH", "OR MIT")) {
            List<Finding> findings = engine.evaluate(
                    pkg, Optional.of(expr), DistributionMode.DISTRIBUTED_BINARY, "LicenseRef-Proprietary", true);
            assertEquals(1, findings.size(), "Expected review finding for: " + expr);
            assertEquals(SpdxLicenseEngine.CATEGORY_LICENSE, findings.get(0).category());
            assertEquals("MEDIUM", findings.get(0).severity());
            assertEquals("LIC-REVIEW", findings.get(0).id());
        }
    }

    @Test
    void evaluate_distributionModesAndProjectLicenseCompatibility() {
        PackageId pkg = new PackageId("maven", "org.example:demo", "1.0.0");

        // INTERNAL: GPL-3.0 allowed, AGPL-3.0 review required
        assertTrue(engine.evaluate(pkg, Optional.of("GPL-3.0"), DistributionMode.INTERNAL, "LicenseRef-Proprietary", true).isEmpty());
        List<Finding> internalAgpl = engine.evaluate(pkg, Optional.of("AGPL-3.0"), DistributionMode.INTERNAL, "LicenseRef-Proprietary", true);
        assertEquals(1, internalAgpl.size());
        assertEquals("MEDIUM", internalAgpl.get(0).severity());

        // NETWORK_SERVICE: GPL-3.0 allowed, AGPL-3.0 blocked (CRITICAL), AGPL-3.0 on AGPL-3.0 project allowed
        assertTrue(engine.evaluate(pkg, Optional.of("GPL-3.0"), DistributionMode.NETWORK_SERVICE, "LicenseRef-Proprietary", true).isEmpty());
        List<Finding> saasAgpl = engine.evaluate(pkg, Optional.of("AGPL-3.0"), DistributionMode.NETWORK_SERVICE, "LicenseRef-Proprietary", true);
        assertEquals(1, saasAgpl.size());
        assertEquals("CRITICAL", saasAgpl.get(0).severity());
        assertTrue(engine.evaluate(pkg, Optional.of("AGPL-3.0"), DistributionMode.NETWORK_SERVICE, "AGPL-3.0", true).isEmpty());

        // DISTRIBUTED_BINARY: weak copyleft needs review on proprietary, compatible on MPL-2.0 / GPL-3.0 project
        List<Finding> weakProp = engine.evaluate(pkg, Optional.of("LGPL-3.0"), DistributionMode.DISTRIBUTED_BINARY, "LicenseRef-Proprietary", true);
        assertEquals(1, weakProp.size());
        assertEquals("MEDIUM", weakProp.get(0).severity());
        assertTrue(engine.evaluate(pkg, Optional.of("LGPL-3.0"), DistributionMode.DISTRIBUTED_BINARY, "MPL-2.0", true).isEmpty());

        // GPL-2.0-only is incompatible with GPL-3.0 project, while GPL-2.0+ (or-later) is compatible
        List<Finding> gpl2OnlyInGpl3 = engine.evaluate(pkg, Optional.of("GPL-2.0-only"), DistributionMode.DISTRIBUTED_BINARY, "GPL-3.0", true);
        assertEquals(1, gpl2OnlyInGpl3.size());
        assertEquals("HIGH", gpl2OnlyInGpl3.get(0).severity());
        assertTrue(engine.evaluate(pkg, Optional.of("GPL-2.0+"), DistributionMode.DISTRIBUTED_BINARY, "GPL-3.0", true).isEmpty());
    }

    @Test
    void evaluate_offlineCacheMiss_returnsUnknownWithZeroNetworkRequests() {
        PackageId pkg = new PackageId("npm", "mystery-pkg", "1.0.0");
        routes.put("/mystery-pkg/1.0.0", new MockResponse(200, "{\"license\":\"MIT\"}"));

        List<Finding> findings = engine.evaluate(
                pkg, Optional.empty(), DistributionMode.DISTRIBUTED_BINARY, "LicenseRef-Proprietary", true);

        assertEquals(0, requestCount.get(), "Offline mode must make zero network requests");
        assertEquals(1, findings.size());
        assertEquals(SpdxLicenseEngine.CATEGORY_UNKNOWN, findings.get(0).category());
        assertEquals("LIC-UNKNOWN", findings.get(0).id());
    }

    @Test
    void evaluate_checksH2CacheFirstInOfflineMode() {
        PackageId pkg = new PackageId("npm", "cached-gpl", "3.0.0");
        cache.putLicense(pkg, "GPL-3.0");

        List<Finding> findings = engine.evaluate(
                pkg, Optional.empty(), DistributionMode.DISTRIBUTED_BINARY, "LicenseRef-Proprietary", true);

        assertEquals(0, requestCount.get());
        assertEquals(1, findings.size());
        assertEquals("HIGH", findings.get(0).severity());
        assertEquals("LIC-INCOMPATIBLE-GPL-3.0", findings.get(0).id());
    }

    @Test
    void evaluate_onlineNpmLookup_fetchesCachesAndReusesH2() {
        PackageId pkg = new PackageId("npm", "@scope/tool", "2.1.0");
        routes.put("/%40scope/tool/2.1.0", new MockResponse(200, "{\"name\":\"@scope/tool\",\"license\":\"MIT License\"}"));

        // First call: cache miss -> fetches from npm registry and stores in H2
        List<Finding> first = engine.evaluate(
                pkg, Optional.empty(), DistributionMode.DISTRIBUTED_BINARY, "LicenseRef-Proprietary", false);
        assertTrue(first.isEmpty());
        assertEquals(1, requestCount.get());
        assertEquals(Optional.of("MIT"), cache.getLicense(pkg));

        // Second call: H2 cache hit -> zero additional HTTP calls
        List<Finding> second = engine.evaluate(
                pkg, Optional.empty(), DistributionMode.DISTRIBUTED_BINARY, "LicenseRef-Proprietary", false);
        assertTrue(second.isEmpty());
        assertEquals(1, requestCount.get());
    }

    @Test
    void evaluate_onlineNpmLegacyObjectAndArrayFormats() {
        PackageId objPkg = new PackageId("npm", "legacy-obj", "1.0.0");
        routes.put("/legacy-obj/1.0.0", new MockResponse(200, "{\"license\":{\"type\":\"GPL-3.0\"}}"));
        List<Finding> objFindings = engine.evaluate(
                objPkg, Optional.empty(), DistributionMode.DISTRIBUTED_BINARY, "LicenseRef-Proprietary", false);
        assertEquals(1, objFindings.size());
        assertEquals("HIGH", objFindings.get(0).severity());

        PackageId arrPkg = new PackageId("npm", "legacy-arr", "1.0.0");
        routes.put("/legacy-arr/1.0.0", new MockResponse(200, "{\"licenses\":[{\"type\":\"GPL-3.0\"},{\"type\":\"MIT\"}]}"));
        List<Finding> arrFindings = engine.evaluate(
                arrPkg, Optional.empty(), DistributionMode.DISTRIBUTED_BINARY, "LicenseRef-Proprietary", false);
        assertTrue(arrFindings.isEmpty());
        assertEquals(Optional.of("GPL-3.0 OR MIT"), cache.getLicense(arrPkg));
    }

    @Test
    void evaluate_onlinePypiLookup_handlesExpressionFieldAndClassifiers() {
        PackageId exprPkg = new PackageId("pypi", "requests", "2.31.0");
        routes.put("/pypi/requests/2.31.0/json",
                new MockResponse(200, "{\"info\":{\"license_expression\":\"Apache-2.0\"}}"));
        assertTrue(engine.evaluate(exprPkg, Optional.empty(), DistributionMode.DISTRIBUTED_BINARY, "LicenseRef-Proprietary", false).isEmpty());
        assertEquals(Optional.of("Apache-2.0"), cache.getLicense(exprPkg));

        PackageId clsPkg = new PackageId("pypi", "gpl-tool", "1.0.0");
        routes.put("/pypi/gpl-tool/1.0.0/json", new MockResponse(200,
                "{\"info\":{\"license\":\"UNKNOWN\",\"classifiers\":[\"License :: OSI Approved :: GNU General Public License v3 (GPLv3)\"]}}"));
        List<Finding> clsFindings = engine.evaluate(
                clsPkg, Optional.empty(), DistributionMode.DISTRIBUTED_BINARY, "LicenseRef-Proprietary", false);
        assertEquals(1, clsFindings.size());
        assertEquals("HIGH", clsFindings.get(0).severity());
        assertEquals(Optional.of("GPL-3.0"), cache.getLicense(clsPkg));
    }

    @Test
    void evaluate_onlineMavenLookup_parsesPomXmlAndHandlesNotFound() {
        PackageId mavenPkg = new PackageId("maven", "com.example:my-lib", "1.4.0");
        String pomXml = """
                <project>
                  <licenses>
                    <license>
                      <name>The Apache Software License, Version 2.0</name>
                    </license>
                  </licenses>
                </project>
                """;
        routes.put("/com/example/my-lib/1.4.0/my-lib-1.4.0.pom", new MockResponse(200, pomXml));

        List<Finding> findings = engine.evaluate(
                mavenPkg, Optional.empty(), DistributionMode.DISTRIBUTED_BINARY, "LicenseRef-Proprietary", false);
        assertTrue(findings.isEmpty());
        assertEquals(Optional.of("Apache-2.0"), cache.getLicense(mavenPkg));

        // 404 or unknown ecosystem returns UNKNOWN finding cleanly
        PackageId missingPkg = new PackageId("maven", "com.example:missing", "9.9.9");
        List<Finding> missingFindings = engine.evaluate(
                missingPkg, Optional.empty(), DistributionMode.DISTRIBUTED_BINARY, "LicenseRef-Proprietary", false);
        assertEquals(1, missingFindings.size());
        assertEquals(SpdxLicenseEngine.CATEGORY_UNKNOWN, missingFindings.get(0).category());

        PackageId unsupportedEco = new PackageId("cargo", "serde", "1.0.0");
        List<Finding> unsupportedFindings = engine.evaluate(
                unsupportedEco, Optional.empty(), DistributionMode.DISTRIBUTED_BINARY, "LicenseRef-Proprietary", false);
        assertEquals(1, unsupportedFindings.size());
        assertEquals(SpdxLicenseEngine.CATEGORY_UNKNOWN, unsupportedFindings.get(0).category());
    }
}
