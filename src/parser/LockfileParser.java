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
     * Only entries with an exact version are returned; entries that cannot be resolved to a
     * registry version are skipped (and reported by {@link #collectWarnings(String)} where relevant).
     *
     * @throws IllegalArgumentException if the content is malformed
     */
    List<PackageId> parse(String content);

    /**
     * Optional parser-level warnings (e.g., unpinned requirements.txt dependencies in FR-1.2).
     */
    default List<Finding> collectWarnings(String content) {
        return List.of();
    }

    /**
     * Licenses declared in the file itself, keyed by the packages returned by {@link #parse(String)}
     * (for example the {@code licenses} of a CycloneDX component or the {@code license} field of an
     * npm lockfile entry). Packages without a declared license are absent from the map.
     * The license engine prefers these over the cache and registry lookups, so offline scans can
     * still evaluate them (UC-2).
     */
    default Map<PackageId, String> declaredLicenses(String content) {
        return Map.of();
    }
}
