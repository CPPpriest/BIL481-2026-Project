package typosquat;

import org.junit.jupiter.api.Test;
import core.Finding;
import core.PackageId;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TyposquattingEngineTest {

    @Test
    void analyze_flagsTyposquatAsCriticalAndIgnoresExactPopularOrMavenPackages() {
        TyposquattingEngine engine = new TyposquattingEngine(
                Set.of("lodash", "express"),
                Set.of("requests", "pip"),
                pkg -> true
        );

        List<PackageId> targets = List.of(
                new PackageId("PyPI", "reqeusts", "2.31.0"),
                new PackageId("PyPI", "requests", "2.31.0"),
                new PackageId("Maven", "org.example:reqeusts", "1.0.0"),
                new PackageId("PyPI", "xyz", "1.0.0") // distance 3 from pip -> safe
        );

        List<Finding> findings = engine.analyze(targets, 2.0, true);
        assertEquals(1, findings.size());
        assertEquals("TYPOSQUAT-reqeusts", findings.get(0).id());
        assertEquals("CRITICAL", findings.get(0).severity());
        assertEquals("TYPOSQUATTING", findings.get(0).category());
    }

    @Test
    void analyze_detectsSlopsquattingWhenRegistryReturns404AndSkipsNetworkWhenOffline() {
        AtomicInteger checks = new AtomicInteger(0);
        TyposquattingEngine engine = new TyposquattingEngine(
                Set.of("lodash"),
                Set.of("requests"),
                pkg -> {
                    checks.incrementAndGet();
                    return false; // simulate HTTP 404
                }
        );

        PackageId ghost = new PackageId("npm", "totally-hallucinated-ai-lib", "1.0.0");

        // Offline: zero registry checks
        List<Finding> offlineFindings = engine.analyze(List.of(ghost), 2.0, true);
        assertEquals(0, checks.get());
        assertTrue(offlineFindings.isEmpty());

        // Online: HTTP 404 produces WARN slopsquatting finding
        List<Finding> onlineFindings = engine.analyze(List.of(ghost), 2.0, false);
        assertEquals(1, checks.get());
        assertEquals(1, onlineFindings.size());
        assertEquals("WARN", onlineFindings.get(0).severity());
        assertTrue(onlineFindings.get(0).id().startsWith("SLOPSQUAT-"));
    }

    @Test
    void analyze_resolvesTiesByNameAndRecognizesEquivalentPyPiNames() {
        TyposquattingEngine engine = new TyposquattingEngine(
                Set.of("robot", "cobot"),
                Set.of("scikit-learn", "scikit-learns"),
                pkg -> true
        );

        var findings = engine.analyze(List.of(
                new PackageId("npm", "xobot", "1"),
                new PackageId("PyPI", "Scikit._Learn", "1")), 2, true);

        assertEquals(1, findings.size());
        assertTrue(findings.getFirst().message().contains("popular package 'cobot'"));
    }

    @Test
    void packagedSnapshotsContainFifteenThousandUniqueNamesPerEcosystem() throws IOException {
        for (String resource : List.of("/top-npm.txt", "/top-pypi.txt")) {
            try (var stream = TyposquattingEngine.class.getResourceAsStream(resource)) {
                assertNotNull(stream, resource);
                try (var reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                    long count = reader.lines().map(String::strip)
                            .filter(line -> !line.isEmpty() && !line.startsWith("#"))
                            .distinct().count();
                    assertEquals(15_000, count, resource);
                }
            }
        }
    }
}