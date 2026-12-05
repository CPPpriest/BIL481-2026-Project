package parser;

import core.Finding;
import core.PackageId;

import java.util.List;
import java.util.Map;

/**
 * Common contract for all dependency lockfile and SBOM parsers (FR-1.1, FR-1.2).
 */
public interface LockfileParser {

    /**
     * Returns true if this parser handles the given lockfile or SBOM file name.
     */
    boolean supports(String fileName);

    /**
     * Parses raw lockfile content into a deterministic list of resolved packages.
     */
    List<PackageId> parse(String content);

    /** Parses by file name and can include unresolved names for the scan's name checks. */
    default List<PackageId> parse(String fileName, String content) {
        return parse(content);
    }

    default List<Finding> collectWarnings(String fileName, String content) {
        return collectWarnings(content);
    }

    /**
     * Returns licenses supplied by the lockfile or SBOM. The license engine can evaluate these
     * declarations even in offline scans.
     */
    default Map<PackageId, String> declaredLicenses(String content) {
        return Map.of();
    }

    /**
     * Optional parser-level warnings (e.g., unpinned requirements.txt dependencies in FR-1.2).
     */
    default List<Finding> collectWarnings(String content) {
        return List.of();
    }
}
