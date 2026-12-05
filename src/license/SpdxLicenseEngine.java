package license;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import cache.H2MetadataCache;
import core.Finding;
import core.MetadataHttp;
import core.PackageId;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;

/**
 * Evaluates SPDX license expressions against project license and distribution mode (UC-2, FR-4.1, FR-4.2).
 */
public class SpdxLicenseEngine implements LicenseEngine {

    private static final Set<String> STRONG_COPYLEFT = Set.of(
            "GPL-1.0", "GPL-1.0-ONLY", "GPL-1.0-OR-LATER",
            "GPL-2.0", "GPL-2.0-ONLY", "GPL-2.0-OR-LATER",
            "GPL-3.0", "GPL-3.0-ONLY", "GPL-3.0-OR-LATER",
            "AGPL-3.0", "AGPL-3.0-ONLY", "AGPL-3.0-OR-LATER"
    );

    private static final Set<String> NETWORK_COPYLEFT = Set.of(
            "AGPL-3.0", "AGPL-3.0-ONLY", "AGPL-3.0-OR-LATER"
    );

    private static final Set<String> PERMISSIVE = Set.of(
            "MIT", "APACHE-2.0", "BSD-2-CLAUSE", "BSD-3-CLAUSE",
            "ISC", "UNLICENSE", "0BSD", "CC0-1.0", "ZLIB", "WTFPL"
    );

    private static final int MAX_EXPRESSION_LENGTH = 4_096;
    private static final int MAX_METADATA_BYTES = 2 * 1024 * 1024;
    private static final Pattern IDENTIFIER = Pattern.compile("[A-Z0-9][A-Z0-9.:-]*[+]?");
    private static final Set<String> OPERATORS = Set.of("AND", "OR", "WITH");

    private final H2MetadataCache cache;
    private final Function<PackageId, Optional<String>> remoteFetcher;

    public SpdxLicenseEngine(H2MetadataCache cache) {
        this(cache, defaultRegistryFetcher());
    }

    /**
     * Test-friendly constructor allowing deterministic offline/mocked license resolution.
     */
    public SpdxLicenseEngine(H2MetadataCache cache, Function<PackageId, Optional<String>> remoteFetcher) {
        this.cache = Objects.requireNonNull(cache, "cache must not be null");
        this.remoteFetcher = Objects.requireNonNull(remoteFetcher, "remoteFetcher must not be null");
    }

    @Override
    public List<Finding> evaluate(
            PackageId pkg,
            Optional<String> declaredLicense,
            DistributionMode distributionMode,
            String projectLicense,
            boolean offlineMode) {

        Objects.requireNonNull(pkg, "pkg must not be null");
        Objects.requireNonNull(distributionMode, "distributionMode must not be null");
        Objects.requireNonNull(projectLicense, "projectLicense must not be null");

        Optional<String> spdxOpt = (declaredLicense == null ? Optional.<String>empty() : declaredLicense)
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .or(() -> resolveSpdx(pkg, offlineMode));

        if (spdxOpt.isEmpty() || spdxOpt.get().isBlank() || "UNKNOWN".equalsIgnoreCase(spdxOpt.get())) {
            return List.of(new Finding(
                    "LIC-UNKNOWN-" + pkg.name(),
                    pkg,
                    "LICENSE",
                    "MEDIUM",
                    "License metadata could not be resolved (UNKNOWN)" + (offlineMode ? " in offline mode." : ".")
            ));
        }

        String spdx = spdxOpt.get().trim();
        Compatibility decision = checkExpression(spdx, projectLicense, distributionMode);
        if (decision == Compatibility.REVIEW) {
            return List.of(new Finding(
                    "LIC-REVIEW-" + pkg.normalizedName(), pkg, "LICENSE", "MEDIUM",
                    "The license metadata could not be verified against the configured compatibility rules."
            ));
        }
        if (decision == Compatibility.INCOMPATIBLE) {
            return List.of(new Finding(
                    "LIC-INCOMPATIBLE-" + sanitizeId(spdx),
                    pkg,
                    "LICENSE",
                    "HIGH",
                    "License '" + spdx + "' is incompatible with project license '" + projectLicense
                            + "' under distribution mode " + distributionMode + "."
            ));
        }
        return List.of();
    }

    private Optional<String> resolveSpdx(PackageId pkg, boolean offline) {
        Optional<String> cached = cache.getLicense(pkg);
        if (cached.isPresent()) {
            return cached;
        }
        if (offline || !pkg.hasResolvedVersion() || !pkg.hasRegistryName()) {
            return Optional.empty();
        }
        Optional<String> fetched = remoteFetcher.apply(pkg);
        fetched.filter(s -> !s.isBlank() && s.length() <= 255).ifPresent(spdx -> cache.putLicense(pkg, spdx));
        return fetched;
    }

    private Compatibility checkExpression(String expression, String projectLicense, DistributionMode mode) {
        if (expression.length() > MAX_EXPRESSION_LENGTH) {
            return Compatibility.REVIEW;
        }

        String normalized = switch (expression.toUpperCase(Locale.ROOT)) {
            case "MIT LICENSE" -> "MIT";
            case "APACHE LICENSE, VERSION 2.0", "APACHE 2.0" -> "APACHE-2.0";
            default -> expression.toUpperCase(Locale.ROOT);
        };
        var parser = new Expression(normalized, projectLicense, mode);
        try {
            return parser.parse();
        } catch (IllegalArgumentException e) {
            return Compatibility.REVIEW;
        }
    }

    private static Compatibility compatibility(String id, String exception, String projectLicense, DistributionMode mode) {
        String license = normalizeId(id);
        String project = normalizeId(projectLicense.toUpperCase(Locale.ROOT));
        boolean classpath = "CLASSPATH-EXCEPTION-2.0".equals(exception)
                && ("GPL-2.0-ONLY".equals(license) || "GPL-2.0-OR-LATER".equals(license));
        boolean lesserGpl3 = ("LGPL-3.0-ONLY".equals(license) || "LGPL-3.0-OR-LATER".equals(license))
                && ("GPL-3.0-ONLY".equals(project) || "GPL-3.0-OR-LATER".equals(project));
        boolean knownException = exception.isEmpty()
                || ("LLVM-EXCEPTION".equals(exception) && "APACHE-2.0".equals(license));
        if (classpath) {
            return Compatibility.COMPATIBLE;
        }
        Compatibility allowed = knownException ? Compatibility.COMPATIBLE : Compatibility.REVIEW;
        if (lesserGpl3 || PERMISSIVE.contains(license) || license.equals(project)) {
            return allowed;
        }
        if (!STRONG_COPYLEFT.contains(license)) {
            return Compatibility.REVIEW;
        }
        if (mode == DistributionMode.INTERNAL) {
            return allowed;
        }
        if ("LICENSEREF-PROPRIETARY".equals(project) || PERMISSIVE.contains(project)) {
            if (mode == DistributionMode.DISTRIBUTED_BINARY || NETWORK_COPYLEFT.contains(license)) {
                return Compatibility.INCOMPATIBLE;
            }
            return allowed;
        }
        return Compatibility.REVIEW;
    }

    private static String normalizeId(String id) {
        if (id.matches("(?:A?GPL|LGPL)-[123]\\.0[+]?")) {
            return id.endsWith("+") ? id.substring(0, id.length() - 1) + "-OR-LATER" : id + "-ONLY";
        }
        return id;
    }

    private enum Compatibility {
        INCOMPATIBLE, REVIEW, COMPATIBLE
    }

    /** Parses the precedence of SPDX expressions before applying the project's compatibility rules. */
    private static final class Expression {
        private final String[] tokens;
        private final String projectLicense;
        private final DistributionMode mode;
        private int position;

        private Expression(String expression, String projectLicense, DistributionMode mode) {
            this.tokens = expression.replace("(", " ( ").replace(")", " ) ").strip().split("\\s+");
            this.projectLicense = projectLicense;
            this.mode = mode;
        }

        private Compatibility parse() {
            Compatibility result = parseOr(0);
            if (position != tokens.length) {
                throw new IllegalArgumentException("Unexpected token in SPDX expression.");
            }
            return result;
        }

        private Compatibility parseOr(int depth) {
            Compatibility result = parseAnd(depth);
            while (consume("OR")) {
                Compatibility alternative = parseAnd(depth);
                if (alternative.compareTo(result) > 0) {
                    result = alternative;
                }
            }
            return result;
        }

        private Compatibility parseAnd(int depth) {
            Compatibility result = parseTerm(depth);
            while (consume("AND")) {
                Compatibility requirement = parseTerm(depth);
                if (requirement.compareTo(result) < 0) {
                    result = requirement;
                }
            }
            return result;
        }

        private Compatibility parseTerm(int depth) {
            if (depth > 32) {
                throw new IllegalArgumentException("SPDX expression nesting exceeds the supported limit.");
            }
            if (consume("(")) {
                Compatibility result = parseOr(depth + 1);
                if (!consume(")")) {
                    throw new IllegalArgumentException("Missing closing parenthesis in SPDX expression.");
                }
                return result;
            }
            String license = takeIdentifier();
            String exception = consume("WITH") ? takeIdentifier() : "";
            return compatibility(license, exception, projectLicense, mode);
        }

        private String takeIdentifier() {
            if (position >= tokens.length || OPERATORS.contains(tokens[position])
                    || !IDENTIFIER.matcher(tokens[position]).matches()) {
                throw new IllegalArgumentException("Invalid SPDX identifier.");
            }
            return tokens[position++];
        }

        private boolean consume(String token) {
            if (position < tokens.length && tokens[position].equals(token)) {
                position++;
                return true;
            }
            return false;
        }
    }

    private String sanitizeId(String spdx) {
        return spdx.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    private static Function<PackageId, Optional<String>> defaultRegistryFetcher() {
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        ObjectMapper mapper = new ObjectMapper();

        return pkg -> {
            try {
                String eco = pkg.ecosystem().toLowerCase(Locale.ROOT);
                String encodedName = URLEncoder.encode(pkg.normalizedName(), StandardCharsets.UTF_8);
                String encodedVersion = URLEncoder.encode(pkg.version(), StandardCharsets.UTF_8);
                URI uri;
                if ("npm".equals(eco)) {
                    uri = URI.create("https://registry.npmjs.org/" + encodedName + "/" + encodedVersion);
                } else if ("pypi".equals(eco)) {
                    uri = URI.create("https://pypi.org/pypi/" + encodedName + "/" + encodedVersion + "/json");
                } else {
                    return Optional.empty();
                }

                HttpRequest request = HttpRequest.newBuilder(uri)
                        .timeout(Duration.ofSeconds(5))
                        .GET()
                        .build();
                var response = MetadataHttp.fetch(client, request, MAX_METADATA_BYTES);
                if (response.statusCode() != 200) {
                    return Optional.empty();
                }
                JsonNode root = mapper.readTree(response.body());
                if ("npm".equals(eco)) {
                    JsonNode lic = root.path("license");
                    return nonBlank(lic.isTextual() ? lic.asText() : lic.path("type").asText());
                }
                JsonNode info = root.path("info");
                return nonBlank(info.path("license_expression").asText(""))
                        .or(() -> nonBlank(info.path("license").asText("")));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return Optional.empty();
            } catch (IOException | IllegalArgumentException e) {
                return Optional.empty();
            }
        };
    }

    private static Optional<String> nonBlank(String value) {
        return Optional.of(value.trim()).filter(text -> !text.isEmpty());
    }
}