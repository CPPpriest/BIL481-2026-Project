package diff;

import core.VersionOrder;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VersionComparatorTest {

    /** Asserts that every version in the list is strictly older than the next one. */
    private static void assertAscending(String ecosystem, List<String> versions) {
        for (int i = 0; i < versions.size(); i++) {
            for (int j = 0; j < versions.size(); j++) {
                int expected = Integer.compare(i, j);
                int actual = Integer.signum(VersionOrder.compare(ecosystem, versions.get(i), versions.get(j)));
                assertEquals(expected, actual,
                        ecosystem + ": compare(" + versions.get(i) + ", " + versions.get(j) + ")");
            }
        }
    }

    @Test
    void npm_followsSemverPrecedence() {
        // Example ordering from the Semantic Versioning 2.0.0 specification, section 11.
        assertAscending("npm", List.of(
                "1.0.0-alpha", "1.0.0-alpha.1", "1.0.0-alpha.beta", "1.0.0-beta", "1.0.0-beta.2",
                "1.0.0-beta.11", "1.0.0-rc.1", "1.0.0", "1.0.1", "1.2.0", "1.10.0", "2.0.0"));
    }

    @Test
    void npm_ignoresBuildMetadataAndLeadingV() {
        assertEquals(0, VersionOrder.compare("npm", "1.0.0+build.1", "1.0.0+build.2"));
        assertEquals(0, VersionOrder.compare("npm", "v1.2.3", "1.2.3"));
    }

    @Test
    void pypi_followsPep440Ordering() {
        // Ordering example from PEP 440, "Summary of permitted suffixes and relative ordering".
        assertAscending("PyPI", List.of(
                "1.dev0", "1.0.dev456", "1.0a1", "1.0a2.dev456", "1.0a12.dev456", "1.0a12",
                "1.0b1.dev456", "1.0b2", "1.0b2.post345.dev456", "1.0b2.post345",
                "1.0rc1.dev456", "1.0rc1", "1.0", "1.0+abc.5", "1.0+abc.7", "1.0+5",
                "1.0.post456.dev34", "1.0.post456", "1.0.15", "1.1.dev1", "1!0.5"));
    }

    @Test
    void pypi_normalizesSpellingsAndTrailingZeros() {
        assertEquals(0, VersionOrder.compare("PyPI", "1.0", "1.0.0"));
        assertEquals(0, VersionOrder.compare("pypi", "1.0RC1", "1.0rc1"));
        assertEquals(0, VersionOrder.compare("PyPI", "1.0-alpha-1", "1.0a1"));
        assertEquals(0, VersionOrder.compare("PyPI", "1.0-1", "1.0.post1"));
        assertTrue(VersionOrder.compare("PyPI", "2.0.0rc1", "2.0.0") < 0);
    }

    @Test
    void maven_followsQualifierOrdering() {
        assertAscending("Maven", List.of(
                "1.0-alpha-1", "1.0-beta-1", "1.0-milestone-1", "1.0-rc-1", "1.0-SNAPSHOT",
                "1.0", "1.0-sp-1", "1.0.1", "1.1", "1.10", "2.0"));
        assertEquals(0, VersionOrder.compare("Maven", "1.0", "1.0.0"));
        assertEquals(0, VersionOrder.compare("Maven", "1.0.Final", "1.0"));
        assertTrue(VersionOrder.compare("Maven", "2.15.0-rc1", "2.15.0") < 0);
    }

    @Test
    void unparseableVersionsFallBackWithoutThrowing() {
        assertTrue(VersionOrder.compare("npm", "not-a-version", "also-not") != 0);
        assertTrue(VersionOrder.compare("PyPI", "2024.01.15-custom", "2024.01.16-custom") < 0);
        assertTrue(VersionOrder.compare("unknown", "1.9", "1.10") < 0);
        assertTrue(VersionOrder.compare("npm", "99999999999999999999.0.0", "100000000000000000000.0.0") < 0);
    }

    @Test
    void pypi_ordersEpochsBeyondLongAndParsersKeepExactLockVersions() {
        assertAscending("PyPI", List.of("1!9.0", "99999999999999999999!0.1", "100000000000000000000!0.1"));
        assertTrue(VersionOrder.isNpmVersion("v3.2.1-rc.1"));
        assertFalse(VersionOrder.isNpmVersion("3.2"));
        assertFalse(VersionOrder.isNpmVersion("1.2.3-alpha..1"));
        assertAscending("npm", List.of("file:local-package", "1.0.0-rc.1", "1.0.0"));
    }
}
