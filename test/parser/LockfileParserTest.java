package parser;

import org.junit.jupiter.api.Test;
import core.PackageId;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LockfileParserTest {

    @Test
    void npmParser_supportsOnlyPackageLockJson() {
        NpmLockfileParser parser = new NpmLockfileParser();

        assertTrue(parser.supports("package-lock.json"));
        assertTrue(parser.supports("frontend/package-lock.json"));
        assertFalse(parser.supports("package.json"));
        assertFalse(parser.supports(null));
    }

    @Test
    void npmParser_parsesV2V3AndV1Lockfiles() {
        NpmLockfileParser parser = new NpmLockfileParser();

        String v3Json = """
                {
                  "lockfileVersion": 3,
                  "packages": {
                    "": { "name": "demo-app", "version": "1.0.0" },
                    "node_modules/cross-spawn": { "version": "7.0.3" },
                    "node_modules/@scope/pkg": { "version": "2.1.0" }
                  }
                }
                """;

        List<PackageId> v3Packages = parser.parse(v3Json);
        assertEquals(List.of(
                new PackageId("npm", "@scope/pkg", "2.1.0"),
                new PackageId("npm", "cross-spawn", "7.0.3")
        ), v3Packages);

        String v1Json = """
                {
                  "lockfileVersion": 1,
                  "dependencies": {
                    "lodash": {
                      "version": "4.17.21",
                      "dependencies": {
                        "debug": { "version": "4.3.4" }
                      }
                    }
                  }
                }
                """;

        List<PackageId> v1Packages = parser.parse(v1Json);
        assertEquals(List.of(
                new PackageId("npm", "debug", "4.3.4"),
                new PackageId("npm", "lodash", "4.17.21")
        ), v1Packages);

        assertTrue(parser.parse("   ").isEmpty());
        assertThrows(IllegalArgumentException.class, () -> parser.parse("{invalid-json"));
    }

    @Test
    void cycloneDxParser_parsesMavenNpmAndPypiComponents() {
        CycloneDxParser parser = new CycloneDxParser();

        assertTrue(parser.supports("target/bom.json"));
        assertTrue(parser.supports("cyclonedx-report.json"));
        assertFalse(parser.supports("pom.xml"));
        assertFalse(parser.supports(null));

        String sbomJson = """
                {
                  "bomFormat": "CycloneDX",
                  "components": [
                    { "group": "org.junit.jupiter", "name": "junit-jupiter", "version": "5.11.0", "purl": "pkg:maven/org.junit.jupiter/junit-jupiter@5.11.0" },
                    { "name": "cross-spawn", "version": "7.0.3", "purl": "pkg:npm/cross-spawn@7.0.3" },
                    { "name": "requests", "version": "2.31.0", "purl": "pkg:pypi/requests@2.31.0" },
                    { "name": "missing-version", "version": "" }
                  ]
                }
                """;

        List<PackageId> packages = parser.parse(sbomJson);
        assertEquals(3, packages.size());
        assertTrue(packages.contains(new PackageId("Maven", "org.junit.jupiter:junit-jupiter", "5.11.0")));
        assertTrue(packages.contains(new PackageId("npm", "cross-spawn", "7.0.3")));
        assertTrue(packages.contains(new PackageId("PyPI", "requests", "2.31.0")));

        assertTrue(parser.parse("").isEmpty());
        assertThrows(IllegalArgumentException.class, () -> parser.parse("{broken"));
    }
}