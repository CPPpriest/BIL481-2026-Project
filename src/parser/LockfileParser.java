package parser;

import core.Finding;
import core.PackageId;

import java.util.List;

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

    /**
     * Optional parser-level warnings (e.g., unpinned requirements.txt dependencies in FR-1.2).
     */
    default List<Finding> collectWarnings(String content) {
        return List.of();
    }
}