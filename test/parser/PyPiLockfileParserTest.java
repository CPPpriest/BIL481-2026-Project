package parser;

import org.junit.jupiter.api.Test;
import core.Finding;
import core.PackageId;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PyPiLockfileParserTest {

    @Test
    void supports_recognizesRequirementsPoetryAndUvLockfiles() {
        PyPiLockfileParser parser = new PyPiLockfileParser();

        assertTrue(parser.supports("requirements.txt"));
        assertTrue(parser.supports("backend/poetry.lock"));
        assertTrue(parser.supports("uv.lock"));
        assertFalse(parser.supports("package-lock.json"));
        assertFalse(parser.supports(null));
    }

    @Test
    void parseAndCollectWarnings_handlesPinnedAndUnpinnedRequirements() {
        PyPiLockfileParser parser = new PyPiLockfileParser();

        String requirements = """
                # Production deps
                -r base.txt
                requests==2.31.0 ; python_version >= "3.8"
                flask>=3.0.0
                numpy
                """;

        // Unpinned entries have no version to scan: they are reported as warnings only (FR-1.2).
        List<PackageId> packages = parser.parse(requirements);
        assertEquals(List.of(new PackageId("PyPI", "requests", "2.31.0")), packages);

        List<Finding> warnings = parser.collectWarnings(requirements);
        assertEquals(List.of("UNPINNED-flask", "UNPINNED-numpy"), warnings.stream().map(Finding::id).toList());
        assertTrue(warnings.stream().allMatch(f -> "WARN".equals(f.severity()) && "PARSER".equals(f.category())));
    }

    @Test
    void parse_handlesExtrasHashesContinuationsAndInlineComments() {
        PyPiLockfileParser parser = new PyPiLockfileParser();

        String requirements = """
                --index-url https://pypi.org/simple
                requests[security,socks] == 2.31.0  # pinned with extras
                urllib3==2.2.1 \\
                    --hash=sha256:aaaa \\
                    --hash=sha256:bbbb
                certifi===2024.2.2
                idna==3.6,!=3.5
                """;

        assertEquals(List.of(
                new PackageId("PyPI", "certifi", "2024.2.2"),
                new PackageId("PyPI", "idna", "3.6"),
                new PackageId("PyPI", "requests", "2.31.0"),
                new PackageId("PyPI", "urllib3", "2.2.1")
        ), parser.parse(requirements));
        assertTrue(parser.collectWarnings(requirements).isEmpty());
    }

    @Test
    void collectWarnings_flagsWildcardsDirectReferencesAndLocalPaths() {
        PyPiLockfileParser parser = new PyPiLockfileParser();

        String requirements = """
                django==4.*
                mylib @ git+https://example.com/mylib.git#egg=mylib
                ./vendor/local_pkg
                -e .
                django~=4.2
                """;

        assertTrue(parser.parse(requirements).isEmpty());
        assertEquals(List.of("UNPINNED-django", "UNPINNED-mylib", "UNPINNED-./vendor/local_pkg"),
                parser.collectWarnings(requirements).stream().map(Finding::id).toList());
    }

    @Test
    void parse_readsPoetryAndUvTomlPackageBlocks() {
        PyPiLockfileParser parser = new PyPiLockfileParser();

        String poetryLock = """
                [[package]]
                name = "requests"
                version = "2.31.0"

                [package.dependencies]
                urllib3 = ">=1.21.1"

                [[package]]
                name = "urllib3"
                version = "2.2.1"
                """;

        List<PackageId> packages = parser.parse(poetryLock);
        assertEquals(List.of(
                new PackageId("PyPI", "requests", "2.31.0"),
                new PackageId("PyPI", "urllib3", "2.2.1")
        ), packages);
        assertTrue(parser.collectWarnings(poetryLock).isEmpty());
    }

    @Test
    void parse_skipsPoetryPackagesFromGitOrPathSources() {
        PyPiLockfileParser parser = new PyPiLockfileParser();

        String poetryLock = """
                [[package]]
                name = "internal-tool"
                version = "0.3.0"

                [package.source]
                type = "git"
                url = "https://example.com/internal-tool.git"
                reference = "main"

                [[package]]
                name = "mirror-pkg"
                version = "1.0.0"

                [package.source]
                type = "legacy"
                url = "https://mirror.example.com/simple"

                [metadata]
                lock-version = "2.0"
                """;

        assertEquals(List.of(new PackageId("PyPI", "mirror-pkg", "1.0.0")), parser.parse(poetryLock));
    }

    @Test
    void parse_skipsUvProjectAndEditableSourcesButKeepsRegistryPackages() {
        PyPiLockfileParser parser = new PyPiLockfileParser();

        String uvLock = """
                version = 1
                requires-python = ">=3.12"

                [[package]]
                name = "demo-app"
                version = "0.1.0"
                source = { editable = "." }
                dependencies = [
                    { name = "requests" },
                ]

                [package.metadata]
                requires-dist = [{ name = "requests", specifier = ">=2.31" }]

                [[package]]
                name = "requests"
                version = "2.31.0"
                source = { registry = "https://pypi.org/simple" }
                dependencies = [
                    { name = "certifi" },
                ]
                sdist = { url = "https://files.pythonhosted.org/requests-2.31.0.tar.gz", hash = "sha256:00" }

                [[package]]
                name = "certifi"
                version = "2024.2.2"
                source = { registry = "https://pypi.org/simple" }
                """;

        assertEquals(List.of(
                new PackageId("PyPI", "certifi", "2024.2.2"),
                new PackageId("PyPI", "requests", "2.31.0")
        ), parser.parse(uvLock));
    }
}
