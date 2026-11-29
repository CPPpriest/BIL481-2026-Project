package tr.edu.etu.bil481.yztr.license;

import com.fasterxml.jackson.databind.JsonNode;
import tr.edu.etu.bil481.yztr.cache.H2MetadataCache;
import tr.edu.etu.bil481.yztr.core.Finding;
import tr.edu.etu.bil481.yztr.core.PackageId;
import tr.edu.etu.bil481.yztr.parser.JacksonParser;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * SPDX license normalization, expression evaluation, and registry lookup engine (UC-2: FR-4.1, FR-4.2).
 *
 * <p>Resolution order:
 * <ol>
 *   <li>Local {@link H2MetadataCache#getLicense(PackageId)}</li>
 *   <li>Caller-supplied {@code declaredLicense} (from lockfile/SBOM)</li>
 *   <li>If {@code offlineMode == true}: return an {@code UNKNOWN} finding with zero network requests</li>
 *   <li>Registry lookup (npm / PyPI / Maven) persisted back into {@link H2MetadataCache#putLicense(PackageId, String)}</li>
 * </ol>
 */
public class SpdxLicenseEngine implements LicenseEngine {

    public static final String CATEGORY_LICENSE = "LICENSE";
    public static final String CATEGORY_UNKNOWN = "UNKNOWN";
    public static final String DEFAULT_NPM_REGISTRY_URL = "https://registry.npmjs.org";
    public static final String DEFAULT_PYPI_REGISTRY_URL = "https://pypi.org";
    public static final String DEFAULT_MAVEN_REGISTRY_URL = "https://repo1.maven.org/maven2";

    private static final Pattern MAVEN_LICENSE_NAME_PATTERN =
            Pattern.compile("<license>.*?<name>\\s*([^<]+?)\\s*</name>.*?</license>",
                    Pattern.DOTALL | Pattern.CASE_INSENSITIVE);

    private static final Set<String> PERMISSIVE_LICENSES = Set.of(
            "MIT", "MIT-0", "APACHE-2.0", "BSD-2-CLAUSE", "BSD-3-CLAUSE", "0BSD",
            "ISC", "UNLICENSE", "CC0-1.0", "ZLIB", "BSL-1.0", "WTFPL",
            "BLUEOAK-1.0.0", "PYTHON-2.0", "PSF-2.0", "POSTGRESQL", "ARTISTIC-2.0"
    );

    private static final Set<String> WEAK_COPYLEFT_LICENSES = Set.of(
            "LGPL-2.0", "LGPL-2.0-ONLY", "LGPL-2.0-OR-LATER",
            "LGPL-2.1", "LGPL-2.1-ONLY", "LGPL-2.1-OR-LATER",
            "LGPL-3.0", "LGPL-3.0-ONLY", "LGPL-3.0-OR-LATER",
            "MPL-2.0", "EPL-1.0", "EPL-2.0", "CDDL-1.0", "CDDL-1.1", "CPL-1.0"
    );

    private static final Set<String> STRONG_COPYLEFT_LICENSES = Set.of(
            "GPL-2.0", "GPL-2.0-ONLY", "GPL-2.0-OR-LATER",
            "GPL-3.0", "GPL-3.0-ONLY", "GPL-3.0-OR-LATER"
    );

    private static final Set<String> NETWORK_COPYLEFT_LICENSES = Set.of(
            "AGPL-3.0", "AGPL-3.0-ONLY", "AGPL-3.0-OR-LATER", "SSPL-1.0"
    );

    private static final Set<String> LINKING_EXCEPTIONS = Set.of(
            "CLASSPATH-EXCEPTION-2.0",
            "GCC-EXCEPTION-3.1",
            "LLVM-EXCEPTION",
            "AUTOCONF-EXCEPTION-2.0",
            "AUTOCONF-EXCEPTION-3.0",
            "BISON-EXCEPTION-2.2",
            "FONT-EXCEPTION-2.0",
            "UNIVERSAL-FOSS-EXCEPTION-1.0"
    );

    private static final Map<String, String> CANONICAL_DISPLAY_NAMES = Map.ofEntries(
            Map.entry("MIT", "MIT"),
            Map.entry("MIT-0", "MIT-0"),
            Map.entry("APACHE-2.0", "Apache-2.0"),
            Map.entry("BSD-2-CLAUSE", "BSD-2-Clause"),
            Map.entry("BSD-3-CLAUSE", "BSD-3-Clause"),
            Map.entry("0BSD", "0BSD"),
            Map.entry("ISC", "ISC"),
            Map.entry("UNLICENSE", "Unlicense"),
            Map.entry("CC0-1.0", "CC0-1.0"),
            Map.entry("ZLIB", "Zlib"),
            Map.entry("BSL-1.0", "BSL-1.0"),
            Map.entry("WTFPL", "WTFPL"),
            Map.entry("BLUEOAK-1.0.0", "BlueOak-1.0.0"),
            Map.entry("PYTHON-2.0", "Python-2.0"),
            Map.entry("PSF-2.0", "PSF-2.0"),
            Map.entry("POSTGRESQL", "PostgreSQL"),
            Map.entry("ARTISTIC-2.0", "Artistic-2.0"),
            Map.entry("LGPL-2.0", "LGPL-2.0"),
            Map.entry("LGPL-2.0-ONLY", "LGPL-2.0-only"),
            Map.entry("LGPL-2.0-OR-LATER", "LGPL-2.0-or-later"),
            Map.entry("LGPL-2.1", "LGPL-2.1"),
            Map.entry("LGPL-2.1-ONLY", "LGPL-2.1-only"),
            Map.entry("LGPL-2.1-OR-LATER", "LGPL-2.1-or-later"),
            Map.entry("LGPL-3.0", "LGPL-3.0"),
            Map.entry("LGPL-3.0-ONLY", "LGPL-3.0-only"),
            Map.entry("LGPL-3.0-OR-LATER", "LGPL-3.0-or-later"),
            Map.entry("MPL-2.0", "MPL-2.0"),
            Map.entry("EPL-1.0", "EPL-1.0"),
            Map.entry("EPL-2.0", "EPL-2.0"),
            Map.entry("CDDL-1.0", "CDDL-1.0"),
            Map.entry("CDDL-1.1", "CDDL-1.1"),
            Map.entry("CPL-1.0", "CPL-1.0"),
            Map.entry("GPL-2.0", "GPL-2.0"),
            Map.entry("GPL-2.0-ONLY", "GPL-2.0-only"),
            Map.entry("GPL-2.0-OR-LATER", "GPL-2.0-or-later"),
            Map.entry("GPL-3.0", "GPL-3.0"),
            Map.entry("GPL-3.0-ONLY", "GPL-3.0-only"),
            Map.entry("GPL-3.0-OR-LATER", "GPL-3.0-or-later"),
            Map.entry("AGPL-3.0", "AGPL-3.0"),
            Map.entry("AGPL-3.0-ONLY", "AGPL-3.0-only"),
            Map.entry("AGPL-3.0-OR-LATER", "AGPL-3.0-or-later"),
            Map.entry("SSPL-1.0", "SSPL-1.0")
    );

    private static final Map<String, String> NORMALIZATION_ALIASES = Map.ofEntries(
            Map.entry("mit license", "MIT"),
            Map.entry("the mit license", "MIT"),
            Map.entry("the mit license (mit)", "MIT"),
            Map.entry("apache 2.0", "Apache-2.0"),
            Map.entry("apache-2", "Apache-2.0"),
            Map.entry("apache 2", "Apache-2.0"),
            Map.entry("apache license 2.0", "Apache-2.0"),
            Map.entry("apache license, version 2.0", "Apache-2.0"),
            Map.entry("the apache software license, version 2.0", "Apache-2.0"),
            Map.entry("apache software license", "Apache-2.0"),
            Map.entry("bsd", "BSD-3-Clause"),
            Map.entry("bsd license", "BSD-3-Clause"),
            Map.entry("new bsd license", "BSD-3-Clause"),
            Map.entry("revised bsd license", "BSD-3-Clause"),
            Map.entry("bsd 3-clause", "BSD-3-Clause"),
            Map.entry("bsd 3-clause license", "BSD-3-Clause"),
            Map.entry("bsd 2-clause", "BSD-2-Clause"),
            Map.entry("simplified bsd license", "BSD-2-Clause"),
            Map.entry("isc license", "ISC"),
            Map.entry("the unlicense", "Unlicense"),
            Map.entry("cc0 1.0", "CC0-1.0"),
            Map.entry("mpl 2.0", "MPL-2.0"),
            Map.entry("mozilla public license 2.0", "MPL-2.0"),
            Map.entry("mozilla public license 2.0 (mpl 2.0)", "MPL-2.0"),
            Map.entry("epl 1.0", "EPL-1.0"),
            Map.entry("eclipse public license 1.0", "EPL-1.0"),
            Map.entry("epl 2.0", "EPL-2.0"),
            Map.entry("eclipse public license 2.0", "EPL-2.0"),
            Map.entry("lgpl 2.1", "LGPL-2.1"),
            Map.entry("gnu lesser general public license v2.1", "LGPL-2.1"),
            Map.entry("lgpl 3.0", "LGPL-3.0"),
            Map.entry("gnu lesser general public license v3 (lgplv3)", "LGPL-3.0"),
            Map.entry("gnu lesser general public license v3", "LGPL-3.0"),
            Map.entry("gplv2", "GPL-2.0"),
            Map.entry("gpl 2.0", "GPL-2.0"),
            Map.entry("gnu general public license v2 (gplv2)", "GPL-2.0"),
            Map.entry("gnu general public license v2", "GPL-2.0"),
            Map.entry("gplv3", "GPL-3.0"),
            Map.entry("gpl 3.0", "GPL-3.0"),
            Map.entry("gnu general public license v3 (gplv3)", "GPL-3.0"),
            Map.entry("gnu general public license v3", "GPL-3.0"),
            Map.entry("gnu general public license v3 or later (gplv3+)", "GPL-3.0-or-later"),
            Map.entry("agplv3", "AGPL-3.0"),
            Map.entry("agpl 3.0", "AGPL-3.0"),
            Map.entry("gnu affero general public license v3", "AGPL-3.0"),
            Map.entry("gnu affero general public license v3 or later (agplv3+)", "AGPL-3.0-or-later")
    );

    private final H2MetadataCache cache;
    private final HttpClient httpClient;
    private final String npmRegistryBaseUrl;
    private final String pypiRegistryBaseUrl;
    private final String mavenRegistryBaseUrl;

    /**
     * Production constructor using default public package registry endpoints and Java 21 HttpClient.
     */
    public SpdxLicenseEngine(H2MetadataCache cache) {
        this(
                cache,
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build(),
                DEFAULT_NPM_REGISTRY_URL,
                DEFAULT_PYPI_REGISTRY_URL,
                DEFAULT_MAVEN_REGISTRY_URL
        );
    }

    /**
     * Overloaded constructor allowing a mock or custom {@link HttpClient} for unit testing.
     */
    public SpdxLicenseEngine(H2MetadataCache cache, HttpClient httpClient) {
        this(
                cache,
                httpClient,
                DEFAULT_NPM_REGISTRY_URL,
                DEFAULT_PYPI_REGISTRY_URL,
                DEFAULT_MAVEN_REGISTRY_URL
        );
    }

    /**
     * Full constructor supporting custom registry base URLs (e.g., local HTTP test server / WireMock).
     */
    public SpdxLicenseEngine(
            H2MetadataCache cache,
            HttpClient httpClient,
            String npmRegistryBaseUrl,
            String pypiRegistryBaseUrl,
            String mavenRegistryBaseUrl) {
        this.cache = Objects.requireNonNull(cache, "H2MetadataCache must not be null");
        this.httpClient = Objects.requireNonNull(httpClient, "HttpClient must not be null");
        this.npmRegistryBaseUrl = stripTrailingSlash(Objects.requireNonNull(npmRegistryBaseUrl, "npmRegistryBaseUrl must not be null"));
        this.pypiRegistryBaseUrl = stripTrailingSlash(Objects.requireNonNull(pypiRegistryBaseUrl, "pypiRegistryBaseUrl must not be null"));
        this.mavenRegistryBaseUrl = stripTrailingSlash(Objects.requireNonNull(mavenRegistryBaseUrl, "mavenRegistryBaseUrl must not be null"));
    }

    @Override
    public List<Finding> evaluate(
            PackageId pkg,
            Optional<String> declaredLicense,
            DistributionMode distributionMode,
            String projectLicense,
            boolean offlineMode) {
        Objects.requireNonNull(pkg, "PackageId must not be null");
        Objects.requireNonNull(distributionMode, "DistributionMode must not be null");
        String effectiveProjectLicense = (projectLicense == null || projectLicense.isBlank())
                ? "LicenseRef-Proprietary"
                : projectLicense.trim();

        // 1. Check H2 metadata cache first
        Optional<String> resolvedLicense = cache.getLicense(pkg)
                .map(String::trim)
                .filter(SpdxLicenseEngine::isMeaningfulLicense);

        // 2. Fall back to declared license from lockfile / SBOM
        if (resolvedLicense.isEmpty() && declaredLicense != null) {
            resolvedLicense = declaredLicense
                    .map(String::trim)
                    .filter(SpdxLicenseEngine::isMeaningfulLicense);
        }

        // 3. Enforce offline mode constraint (FR-4.2: zero network requests)
        if (resolvedLicense.isEmpty()) {
            if (offlineMode) {
                return List.of(createUnknownFinding(
                        pkg,
                        "License metadata unavailable for " + pkg.getFullName()
                                + " in offline mode (cache miss; zero network requests made)."
                ));
            }

            // 4. Online mode: query package registry and persist to H2 cache
            resolvedLicense = fetchLicenseFromRegistry(pkg)
                    .map(String::trim)
                    .filter(SpdxLicenseEngine::isMeaningfulLicense);

            if (resolvedLicense.isEmpty()) {
                return List.of(createUnknownFinding(
                        pkg,
                        "License metadata could not be resolved from registry for " + pkg.getFullName() + "."
                ));
            }
            cache.putLicense(pkg, resolvedLicense.get());
        }

        String normalizedExpr = normalizeExpression(resolvedLicense.get());
        return evaluateNormalizedExpression(pkg, normalizedExpr, distributionMode, effectiveProjectLicense);
    }

    private Optional<String> fetchLicenseFromRegistry(PackageId pkg) {
        String eco = pkg.ecosystem() == null ? "" : pkg.ecosystem().trim().toLowerCase(Locale.ROOT);
        try {
            return switch (eco) {
                case "npm" -> fetchNpmLicense(pkg);
                case "pypi", "python" -> fetchPypiLicense(pkg);
                case "maven" -> fetchMavenLicense(pkg);
                default -> Optional.empty();
            };
        } catch (IOException e) {
            return Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        }
    }

    private Optional<String> fetchNpmLicense(PackageId pkg) throws IOException, InterruptedException {
        String encodedName = encodeNpmPackageName(pkg.name());
        String encodedVersion = urlEncode(pkg.version());
        String url = npmRegistryBaseUrl + "/" + encodedName + "/" + encodedVersion;

        Optional<String> bodyOpt = httpGet(url);
        if (bodyOpt.isEmpty()) {
            return Optional.empty();
        }

        JsonNode root = JacksonParser.parseJson(bodyOpt.get());
        JsonNode licenseNode = root.path("license");
        if (licenseNode.isTextual()) {
            String value = licenseNode.asText().trim();
            if (isMeaningfulLicense(value)) {
                return Optional.of(normalizeExpression(value));
            }
        } else if (licenseNode.isObject()) {
            String type = licenseNode.path("type").asText("").trim();
            if (isMeaningfulLicense(type)) {
                return Optional.of(normalizeExpression(type));
            }
        }

        JsonNode licensesArray = root.path("licenses");
        if (licensesArray.isArray() && !licensesArray.isEmpty()) {
            List<String> parts = new ArrayList<>();
            for (JsonNode entry : licensesArray) {
                String type = entry.isTextual() ? entry.asText("").trim() : entry.path("type").asText("").trim();
                if (isMeaningfulLicense(type)) {
                    parts.add(normalizeExpression(type));
                }
            }
            if (!parts.isEmpty()) {
                return Optional.of(String.join(" OR ", parts));
            }
        }
        return Optional.empty();
    }

    private Optional<String> fetchPypiLicense(PackageId pkg) throws IOException, InterruptedException {
        String url = pypiRegistryBaseUrl + "/pypi/" + urlEncode(pkg.name()) + "/" + urlEncode(pkg.version()) + "/json";
        Optional<String> bodyOpt = httpGet(url);
        if (bodyOpt.isEmpty()) {
            return Optional.empty();
        }

        JsonNode info = JacksonParser.parseJson(bodyOpt.get()).path("info");

        String spdxExpr = info.path("license_expression").asText("").trim();
        if (isMeaningfulLicense(spdxExpr)) {
            return Optional.of(normalizeExpression(spdxExpr));
        }

        String license = info.path("license").asText("").trim();
        if (isMeaningfulLicense(license) && license.length() <= 120) {
            return Optional.of(normalizeExpression(license));
        }

        JsonNode classifiers = info.path("classifiers");
        if (classifiers.isArray()) {
            List<String> matched = new ArrayList<>();
            for (JsonNode classifierNode : classifiers) {
                String classifier = classifierNode.asText("");
                if (classifier.startsWith("License :: OSI Approved :: ")) {
                    String rawName = classifier.substring("License :: OSI Approved :: ".length()).trim();
                    if (isMeaningfulLicense(rawName)) {
                        matched.add(normalizeExpression(rawName));
                    }
                }
            }
            if (!matched.isEmpty()) {
                return Optional.of(String.join(" OR ", matched));
            }
        }
        return Optional.empty();
    }

    private Optional<String> fetchMavenLicense(PackageId pkg) throws IOException, InterruptedException {
        String[] coords = pkg.name().split(":", 2);
        if (coords.length != 2 || coords[0].isBlank() || coords[1].isBlank()) {
            return Optional.empty();
        }
        String groupPath = coords[0].trim().replace('.', '/');
        String artifactId = coords[1].trim();
        String version = pkg.version().trim();
        String url = mavenRegistryBaseUrl + "/" + groupPath + "/" + artifactId + "/"
                + version + "/" + artifactId + "-" + version + ".pom";

        Optional<String> bodyOpt = httpGet(url);
        if (bodyOpt.isEmpty()) {
            return Optional.empty();
        }

        String body = bodyOpt.get().trim();
        if (body.startsWith("{")) {
            JsonNode root = JacksonParser.parseJson(body);
            String lic = root.path("license").asText("").trim();
            return isMeaningfulLicense(lic) ? Optional.of(normalizeExpression(lic)) : Optional.empty();
        }

        Matcher matcher = MAVEN_LICENSE_NAME_PATTERN.matcher(body);
        List<String> licenses = new ArrayList<>();
        while (matcher.find()) {
            String raw = matcher.group(1).trim();
            if (isMeaningfulLicense(raw)) {
                licenses.add(normalizeExpression(raw));
            }
        }
        if (licenses.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(String.join(" OR ", licenses));
    }

    private Optional<String> httpGet(String url) throws IOException, InterruptedException {
        HttpRequest request = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(15))
                .header("Accept", "application/json, application/xml, text/xml;q=0.9")
                .GET()
                .build();

        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 200 || response.statusCode() >= 300 || response.body() == null) {
            return Optional.empty();
        }
        return Optional.of(response.body());
    }

    /**
     * Normalizes raw license text or alias into a canonical SPDX identifier or expression.
     */
    static String normalizeExpression(String raw) {
        String trimmed = raw.trim();
        String aliasMatch = NORMALIZATION_ALIASES.get(trimmed.toLowerCase(Locale.ROOT));
        if (aliasMatch != null) {
            return aliasMatch;
        }
        String upper = trimmed.toUpperCase(Locale.ROOT);
        String canonical = CANONICAL_DISPLAY_NAMES.get(upper);
        if (canonical != null) {
            return canonical;
        }
        return trimmed;
    }

    private List<Finding> evaluateNormalizedExpression(
            PackageId pkg,
            String expression,
            DistributionMode distributionMode,
            String projectLicense) {
        try {
            List<Token> tokens = tokenize(expression);
            if (tokens.isEmpty()) {
                return List.of(createUnknownFinding(pkg, "Empty license expression for " + pkg.getFullName() + "."));
            }
            ExprParser parser = new ExprParser(tokens);
            ExprNode ast = parser.parse();
            EvalResult result = evaluateAst(ast, distributionMode, projectLicense);

            return switch (result.status()) {
                case COMPATIBLE -> List.of();
                case INCOMPATIBLE -> {
                    String offending = String.join(", ", result.details());
                    String primaryId = result.details().isEmpty()
                            ? "INCOMPATIBLE"
                            : result.details().iterator().next().toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9._-]", "-");
                    yield List.of(new Finding(
                            "LIC-INCOMPATIBLE-" + primaryId,
                            pkg,
                            CATEGORY_LICENSE,
                            result.severity(),
                            String.format(
                                    "License '%s' is incompatible with project license '%s' under %s distribution (offending: %s).",
                                    expression, projectLicense, distributionMode, offending)
                    ));
                }
                case REVIEW_REQUIRED -> {
                    String details = String.join(", ", result.details());
                    yield List.of(new Finding(
                            "LIC-REVIEW",
                            pkg,
                            CATEGORY_LICENSE,
                            "MEDIUM",
                            String.format(
                                    "License '%s' requires manual legal review for project license '%s' under %s distribution (%s).",
                                    expression, projectLicense, distributionMode, details)
                    ));
                }
            };
        } catch (IllegalArgumentException parseError) {
            return List.of(new Finding(
                    "LIC-REVIEW",
                    pkg,
                    CATEGORY_LICENSE,
                    "MEDIUM",
                    String.format(
                            "Unrecognized or malformed SPDX license expression '%s' for %s; manual review required (%s).",
                            expression, pkg.getFullName(), parseError.getMessage())
            ));
        }
    }

    private EvalResult evaluateAst(ExprNode node, DistributionMode distributionMode, String projectLicense) {
        if (node instanceof AndNode andNode) {
            EvalResult left = evaluateAst(andNode.left(), distributionMode, projectLicense);
            EvalResult right = evaluateAst(andNode.right(), distributionMode, projectLicense);
            return combineAnd(left, right);
        }
        if (node instanceof OrNode orNode) {
            EvalResult left = evaluateAst(orNode.left(), distributionMode, projectLicense);
            EvalResult right = evaluateAst(orNode.right(), distributionMode, projectLicense);
            return combineOr(left, right);
        }
        if (node instanceof LeafNode leaf) {
            return evaluateLeaf(leaf.licenseId(), leaf.exceptionId(), distributionMode, projectLicense);
        }
        throw new IllegalArgumentException("Unsupported AST node: " + node);
    }

    private EvalResult combineAnd(EvalResult left, EvalResult right) {
        if (left.status() == Status.INCOMPATIBLE || right.status() == Status.INCOMPATIBLE) {
            Set<String> details = new LinkedHashSet<>();
            if (left.status() == Status.INCOMPATIBLE) {
                details.addAll(left.details());
            }
            if (right.status() == Status.INCOMPATIBLE) {
                details.addAll(right.details());
            }
            String severity = ("CRITICAL".equals(left.severity()) || "CRITICAL".equals(right.severity()))
                    ? "CRITICAL"
                    : "HIGH";
            return new EvalResult(Status.INCOMPATIBLE, severity, details);
        }
        if (left.status() == Status.REVIEW_REQUIRED || right.status() == Status.REVIEW_REQUIRED) {
            Set<String> details = new LinkedHashSet<>();
            if (left.status() == Status.REVIEW_REQUIRED) {
                details.addAll(left.details());
            }
            if (right.status() == Status.REVIEW_REQUIRED) {
                details.addAll(right.details());
            }
            return new EvalResult(Status.REVIEW_REQUIRED, "MEDIUM", details);
        }
        return EvalResult.compatible();
    }

    private EvalResult combineOr(EvalResult left, EvalResult right) {
        if (left.status() == Status.COMPATIBLE || right.status() == Status.COMPATIBLE) {
            return EvalResult.compatible();
        }
        if (left.status() == Status.REVIEW_REQUIRED || right.status() == Status.REVIEW_REQUIRED) {
            Set<String> details = new LinkedHashSet<>();
            if (left.status() == Status.REVIEW_REQUIRED) {
                details.addAll(left.details());
            }
            if (right.status() == Status.REVIEW_REQUIRED) {
                details.addAll(right.details());
            }
            return new EvalResult(Status.REVIEW_REQUIRED, "MEDIUM", details);
        }
        Set<String> details = new LinkedHashSet<>(left.details());
        details.addAll(right.details());
        String severity = ("CRITICAL".equals(left.severity()) && "CRITICAL".equals(right.severity()))
                ? "CRITICAL"
                : "HIGH";
        return new EvalResult(Status.INCOMPATIBLE, severity, details);
    }

    private EvalResult evaluateLeaf(
            String rawLicenseId,
            String rawExceptionId,
            DistributionMode distributionMode,
            String projectLicense) {
        String normalizedBase = normalizeLeafId(rawLicenseId);
        String upperBase = normalizedBase.toUpperCase(Locale.ROOT);
        String displayBase = CANONICAL_DISPLAY_NAMES.getOrDefault(upperBase, normalizedBase);

        boolean hasException = rawExceptionId != null && !rawExceptionId.isBlank();
        if (hasException) {
            String upperException = rawExceptionId.trim().toUpperCase(Locale.ROOT);
            if (!LINKING_EXCEPTIONS.contains(upperException)) {
                return new EvalResult(
                        Status.REVIEW_REQUIRED,
                        "MEDIUM",
                        Set.of("unrecognized SPDX exception '" + rawExceptionId.trim() + "'")
                );
            }
        }

        LicenseCategory depCategory = classifyLicense(upperBase);
        if (depCategory == LicenseCategory.UNKNOWN) {
            return new EvalResult(
                    Status.REVIEW_REQUIRED,
                    "MEDIUM",
                    Set.of("unrecognized license '" + rawLicenseId + "'")
            );
        }

        // Permissive licenses are compatible across all project licenses and distribution modes
        if (depCategory == LicenseCategory.PERMISSIVE) {
            return EvalResult.compatible();
        }

        // Linking/classpath exceptions (e.g., GPL-2.0-only WITH Classpath-exception-2.0) relax strong copyleft for dependencies
        if (hasException && (depCategory == LicenseCategory.STRONG_COPYLEFT || depCategory == LicenseCategory.WEAK_COPYLEFT)) {
            return EvalResult.compatible();
        }

        LicenseCategory projectCategory = classifyProjectLicense(projectLicense);
        String upperProject = normalizeLeafId(projectLicense).toUpperCase(Locale.ROOT);

        // Exact same license family match
        if (upperBase.equals(upperProject)) {
            return EvalResult.compatible();
        }

        if (distributionMode == DistributionMode.INTERNAL) {
            if (depCategory == LicenseCategory.NETWORK_COPYLEFT && projectCategory != LicenseCategory.NETWORK_COPYLEFT) {
                return new EvalResult(
                        Status.REVIEW_REQUIRED,
                        "MEDIUM",
                        Set.of("network copyleft license '" + displayBase + "' in internal deployment")
                );
            }
            return EvalResult.compatible();
        }

        if (distributionMode == DistributionMode.NETWORK_SERVICE) {
            if (depCategory == LicenseCategory.NETWORK_COPYLEFT && projectCategory != LicenseCategory.NETWORK_COPYLEFT) {
                return new EvalResult(Status.INCOMPATIBLE, "CRITICAL", Set.of(displayBase));
            }
            return EvalResult.compatible();
        }

        // DistributionMode.DISTRIBUTED_BINARY
        return switch (depCategory) {
            case NETWORK_COPYLEFT -> (projectCategory == LicenseCategory.NETWORK_COPYLEFT)
                    ? EvalResult.compatible()
                    : new EvalResult(Status.INCOMPATIBLE, "CRITICAL", Set.of(displayBase));
            case STRONG_COPYLEFT -> {
                if (projectCategory == LicenseCategory.STRONG_COPYLEFT || projectCategory == LicenseCategory.NETWORK_COPYLEFT) {
                    // GPL-2.0-only is incompatible with GPL-3.0/AGPL-3.0 projects
                    if (upperBase.equals("GPL-2.0-ONLY") && upperProject.contains("3.0")) {
                        yield new EvalResult(Status.INCOMPATIBLE, "HIGH", Set.of(displayBase));
                    }
                    yield EvalResult.compatible();
                }
                yield new EvalResult(Status.INCOMPATIBLE, "HIGH", Set.of(displayBase));
            }
            case WEAK_COPYLEFT -> {
                if (projectCategory == LicenseCategory.STRONG_COPYLEFT
                        || projectCategory == LicenseCategory.NETWORK_COPYLEFT
                        || projectCategory == LicenseCategory.WEAK_COPYLEFT) {
                    yield EvalResult.compatible();
                }
                yield new EvalResult(
                        Status.REVIEW_REQUIRED,
                        "MEDIUM",
                        Set.of("weak copyleft license '" + displayBase + "' requires dynamic-linking/notice compliance")
                );
            }
            case PERMISSIVE -> EvalResult.compatible();
            case UNKNOWN -> new EvalResult(
                    Status.REVIEW_REQUIRED,
                    "MEDIUM",
                    Set.of("unrecognized license '" + rawLicenseId + "'")
            );
        };
    }

    private String normalizeLeafId(String rawId) {
        String trimmed = rawId.trim();
        if (trimmed.endsWith("+")) {
            String base = trimmed.substring(0, trimmed.length() - 1);
            String upperBase = base.toUpperCase(Locale.ROOT);
            if (STRONG_COPYLEFT_LICENSES.contains(upperBase + "-OR-LATER")
                    || WEAK_COPYLEFT_LICENSES.contains(upperBase + "-OR-LATER")
                    || NETWORK_COPYLEFT_LICENSES.contains(upperBase + "-OR-LATER")) {
                return base + "-or-later";
            }
            return base;
        }
        return normalizeExpression(trimmed);
    }

    private LicenseCategory classifyLicense(String upperSpdxId) {
        if (PERMISSIVE_LICENSES.contains(upperSpdxId)) {
            return LicenseCategory.PERMISSIVE;
        }
        if (WEAK_COPYLEFT_LICENSES.contains(upperSpdxId)) {
            return LicenseCategory.WEAK_COPYLEFT;
        }
        if (STRONG_COPYLEFT_LICENSES.contains(upperSpdxId)) {
            return LicenseCategory.STRONG_COPYLEFT;
        }
        if (NETWORK_COPYLEFT_LICENSES.contains(upperSpdxId)) {
            return LicenseCategory.NETWORK_COPYLEFT;
        }
        return LicenseCategory.UNKNOWN;
    }

    private LicenseCategory classifyProjectLicense(String projectLicense) {
        String upper = normalizeLeafId(projectLicense).toUpperCase(Locale.ROOT);
        if (upper.startsWith("LICENSEREF-") || upper.contains("PROPRIETARY")) {
            return LicenseCategory.UNKNOWN; // Treated as proprietary (non-copyleft)
        }
        return classifyLicense(upper);
    }

    private Finding createUnknownFinding(PackageId pkg, String message) {
        return new Finding("LIC-UNKNOWN", pkg, CATEGORY_UNKNOWN, "MEDIUM", message);
    }

    private static boolean isMeaningfulLicense(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        String upper = value.trim().toUpperCase(Locale.ROOT);
        return !upper.equals("UNKNOWN") && !upper.equals("NONE") && !upper.equals("NOASSERTION");
    }

    private static String stripTrailingSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private static String encodeNpmPackageName(String name) {
        if (name.startsWith("@") && name.contains("/")) {
            int slash = name.indexOf('/');
            return urlEncode(name.substring(0, slash)) + "/" + urlEncode(name.substring(slash + 1));
        }
        return urlEncode(name);
    }

    private static String urlEncode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
    }

    // ---- SPDX Expression Tokenizer & Recursive-Descent Parser ----

    private static List<Token> tokenize(String expression) {
        List<Token> tokens = new ArrayList<>();
        int i = 0;
        int len = expression.length();
        while (i < len) {
            char c = expression.charAt(i);
            if (Character.isWhitespace(c)) {
                i++;
            } else if (c == '(') {
                tokens.add(new Token(TokenType.LPAREN, "("));
                i++;
            } else if (c == ')') {
                tokens.add(new Token(TokenType.RPAREN, ")"));
                i++;
            } else {
                int start = i;
                while (i < len && !Character.isWhitespace(expression.charAt(i))
                        && expression.charAt(i) != '(' && expression.charAt(i) != ')') {
                    i++;
                }
                String word = expression.substring(start, i);
                String upper = word.toUpperCase(Locale.ROOT);
                switch (upper) {
                    case "AND" -> tokens.add(new Token(TokenType.AND, word));
                    case "OR" -> tokens.add(new Token(TokenType.OR, word));
                    case "WITH" -> tokens.add(new Token(TokenType.WITH, word));
                    default -> tokens.add(new Token(TokenType.IDENT, word));
                }
            }
        }
        return tokens;
    }

    private static final class ExprParser {
        private final List<Token> tokens;
        private int pos = 0;

        ExprParser(List<Token> tokens) {
            this.tokens = tokens;
        }

        ExprNode parse() {
            ExprNode node = parseOr();
            if (pos < tokens.size()) {
                throw new IllegalArgumentException("Unexpected token '" + tokens.get(pos).text() + "'");
            }
            return node;
        }

        private ExprNode parseOr() {
            ExprNode left = parseAnd();
            while (match(TokenType.OR)) {
                ExprNode right = parseAnd();
                left = new OrNode(left, right);
            }
            return left;
        }

        private ExprNode parseAnd() {
            ExprNode left = parsePrimary();
            while (match(TokenType.AND)) {
                ExprNode right = parsePrimary();
                left = new AndNode(left, right);
            }
            return left;
        }

        private ExprNode parsePrimary() {
            if (pos >= tokens.size()) {
                throw new IllegalArgumentException("Unexpected end of SPDX expression");
            }
            if (match(TokenType.LPAREN)) {
                ExprNode inner = parseOr();
                if (!match(TokenType.RPAREN)) {
                    throw new IllegalArgumentException("Missing closing parenthesis ')'");
                }
                return inner;
            }
            Token current = tokens.get(pos);
            if (current.type() != TokenType.IDENT) {
                throw new IllegalArgumentException("Expected license identifier, found '" + current.text() + "'");
            }
            pos++;
            String exception = null;
            if (match(TokenType.WITH)) {
                if (pos >= tokens.size() || tokens.get(pos).type() != TokenType.IDENT) {
                    throw new IllegalArgumentException("Expected exception identifier after WITH");
                }
                exception = tokens.get(pos++).text();
            }
            return new LeafNode(current.text(), exception);
        }

        private boolean match(TokenType expected) {
            if (pos < tokens.size() && tokens.get(pos).type() == expected) {
                pos++;
                return true;
            }
            return false;
        }
    }

    private enum TokenType { LPAREN, RPAREN, AND, OR, WITH, IDENT }
    private record Token(TokenType type, String text) {}

    private sealed interface ExprNode permits AndNode, OrNode, LeafNode {}
    private record AndNode(ExprNode left, ExprNode right) implements ExprNode {}
    private record OrNode(ExprNode left, ExprNode right) implements ExprNode {}
    private record LeafNode(String licenseId, String exceptionId) implements ExprNode {}

    private enum LicenseCategory { PERMISSIVE, WEAK_COPYLEFT, STRONG_COPYLEFT, NETWORK_COPYLEFT, UNKNOWN }
    private enum Status { COMPATIBLE, REVIEW_REQUIRED, INCOMPATIBLE }

    private record EvalResult(Status status, String severity, Set<String> details) {
        static EvalResult compatible() {
            return new EvalResult(Status.COMPATIBLE, "NONE", Set.of());
        }
    }
}
