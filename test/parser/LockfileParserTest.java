package parser;

import org.junit.jupiter.api.Test;
import core.PackageId;

import java.util.List;
import java.util.Map;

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
    @Test
    void detectsAmbiguousJsonAndResolvesNpmAliasesAndSbomCoordinates() {
        var npm = new NpmLockfileParser();
        assertThrows(IllegalArgumentException.class, () -> npm.parse("{\"packages\":{}, \"packages\":{}}"));
        assertThrows(IllegalArgumentException.class, () -> npm.parse("{\"packages\":[]}"));
        assertThrows(IllegalArgumentException.class, () -> npm.parse("{}{}"));
        assertEquals(List.of(new PackageId("npm", "@scope/real", "1.0.0")), npm.parse("""
                { "lockfileVersion": 1, "dependencies": {
                    "alias": { "version": "npm:@scope/real@1.0.0" }
                } }
                """));

        var sbom = new CycloneDxParser();
        assertThrows(IllegalArgumentException.class, () -> sbom.parse("{\"components\":{}}"));
        assertEquals(List.of(new PackageId("Maven", "example.pkg:project", "1.2.3"),
                new PackageId("npm", "nested", "2.0.0")), sbom.parse("""
                {
                  "bomFormat": "CycloneDX",
                  "components": [
                    { "name": "project", "version": "1.2.3", "purl":"pkg:maven/example.pkg/project@1.2.3" },
                    { "name": "other", "version": "1.2.3", "purl":"pkg:golang/example/other@1.2.3",
                      "components": [{ "name": "nested", "version": "2.0.0", "purl":"pkg:npm/nested@2.0.0" }]
                    }
                  ]
                }
                """));
    }


    @Test
    void npmParser_skipsWorkspaceAndLinkedPackagesAndKeepsNestedVersions() {
        NpmLockfileParser parser = new NpmLockfileParser();

        String json = """
                {
                  "lockfileVersion": 3,
                  "packages": {
                    "": { "name": "monorepo", "version": "1.0.0", "workspaces": ["packages/*"] },
                    "packages/ui": { "name": "@demo/ui", "version": "0.1.0" },
                    "node_modules/@demo/ui": { "resolved": "packages/ui", "link": true },
                    "node_modules/debug": { "version": "4.3.4", "license": "MIT" },
                    "node_modules/express/node_modules/debug": { "version": "2.6.9", "license": "MIT" },
                    "node_modules/my-alias": { "name": "real-pkg", "version": "1.2.3", "license": { "type": "ISC" } }
                  }
                }
                """;

        assertEquals(List.of(
                new PackageId("npm", "debug", "2.6.9"),
                new PackageId("npm", "debug", "4.3.4"),
                new PackageId("npm", "real-pkg", "1.2.3")
        ), parser.parse(json));
        assertEquals(Map.of(
                new PackageId("npm", "debug", "2.6.9"), "MIT",
                new PackageId("npm", "debug", "4.3.4"), "MIT",
                new PackageId("npm", "real-pkg", "1.2.3"), "ISC"
        ), parser.declaredLicenses(json));
    }

    @Test
    void npmParser_v1ResolvesAliasesAndSkipsNonRegistryVersions() {
        NpmLockfileParser parser = new NpmLockfileParser();

        String json = """
                {
                  "lockfileVersion": 1,
                  "dependencies": {
                    "local-lib": { "version": "file:../local-lib" },
                    "forked": { "version": "github:someone/forked#abc123" },
                    "my-alias": { "version": "npm:@scope/real@2.0.0" }
                  }
                }
                """;

        assertEquals(List.of(new PackageId("npm", "@scope/real", "2.0.0")), parser.parse(json));
    }

    @Test
    void cycloneDxParser_readsNestedComponentsPurlNamesAndDeclaredLicenses() {
        CycloneDxParser parser = new CycloneDxParser();

        String sbomJson = """
                {
                  "bomFormat": "CycloneDX",
                  "metadata": { "component": { "name": "my-app", "version": "1.0", "purl": "pkg:maven/com.example/my-app@1.0" } },
                  "components": [
                    {
                      "group": "org.springframework", "name": "spring-core", "version": "6.1.0",
                      "purl": "pkg:maven/org.springframework/spring-core@6.1.0?type=jar",
                      "licenses": [ { "license": { "id": "Apache-2.0" } } ],
                      "components": [
                        { "name": "shaded", "version": "2.0", "purl": "pkg:maven/org.example/shaded@2.0",
                          "licenses": [ { "expression": "MIT OR GPL-2.0-only" } ] }
                      ]
                    },
                    { "name": "core", "version": "7.24.0", "purl": "pkg:npm/%40babel/core@7.24.0",
                      "licenses": [ { "license": { "id": "MIT" } }, { "license": { "name": "Custom License" } } ] },
                    { "name": "golang.org/x/text", "version": "v0.14.0", "purl": "pkg:golang/golang.org/x/text@v0.14.0" },
                    { "group": "legacy", "name": "no-purl", "version": "1.0" }
                  ]
                }
                """;

        assertEquals(List.of(
                new PackageId("Maven", "legacy:no-purl", "1.0"),
                new PackageId("Maven", "org.example:shaded", "2.0"),
                new PackageId("Maven", "org.springframework:spring-core", "6.1.0"),
                new PackageId("npm", "@babel/core", "7.24.0")
        ), parser.parse(sbomJson));

        assertEquals(Map.of(
                new PackageId("Maven", "org.springframework:spring-core", "6.1.0"), "Apache-2.0",
                new PackageId("Maven", "org.example:shaded", "2.0"), "MIT OR GPL-2.0-only",
                new PackageId("npm", "@babel/core", "7.24.0"), "MIT AND (Custom License)"
        ), parser.declaredLicenses(sbomJson));
    }

    @Test
    void retainsVersionEncodedOnlyInPurlAndUsesALaterLicenseDeclaration() {
        var parser = new CycloneDxParser();
        String sbom = """
                {"components": [
                  {"purl":"pkg:maven/example/pack@1.0"},
                  {"purl":"pkg:maven/example/pack@1.0",
                   "licenses":[{"license":{"id":"GPL-3.0-only"}}]},
                  {"purl":"pkg:pypi/example@1.0%2Blocal"}
                ]}
                """;
        var maven = new PackageId("Maven", "example:pack", "1.0");
        assertEquals(List.of(maven, new PackageId("PyPI", "example", "1.0+local")), parser.parse(sbom));
        assertEquals(Map.of(maven, "GPL-3.0-only"), parser.declaredLicenses(sbom));
    }
}
