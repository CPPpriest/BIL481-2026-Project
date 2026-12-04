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

        List<PackageId> packages = parser.parse(requirements);
        assertEquals(List.of(
                new PackageId("PyPI", "flask", "UNPINNED"),
                new PackageId("PyPI", "numpy", "UNPINNED"),
                new PackageId("PyPI", "requests", "2.31.0")
        ), packages);

        List<Finding> warnings = parser.collectWarnings(requirements);
        assertEquals(2, warnings.size());
        assertTrue(warnings.stream().allMatch(f -> "WARN".equals(f.severity()) && "PARSER".equals(f.category())));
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
}