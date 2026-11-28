/**
 * Vulnerability analysis engine for UC-1 (FR-3.1, NFR-1, NFR-4, NFR-5).
 *
 * <p>Evaluates changed dependencies against cached OSV payloads or the OSV.dev REST API
 * using minimal 3-field JSON requests (ecosystem, name, version), deduplicates CVE/GHSA/PYSEC
 * aliases, and suggests the lowest fixed upgrade version.
 *
 * <p>May depend on: {@code tr.edu.etu.bil481.yztr.core}, {@code tr.edu.etu.bil481.yztr.parser},
 * and persistence implementations of {@code OsvVulnerabilityEngine.VulnerabilityCache}.
 */
package tr.edu.etu.bil481.yztr.vuln;