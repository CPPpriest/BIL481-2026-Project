package tr.edu.etu.bil481.yztr.license;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import tr.edu.etu.bil481.yztr.cache.H2MetadataCache;
import tr.edu.etu.bil481.yztr.core.Finding;
import tr.edu.etu.bil481.yztr.core.PackageId;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * Evaluates SPDX license expressions against project license and distribution mode (UC-2, FR-4.1, FR-4.2).
 */
public class SpdxLicenseEngine implements LicenseEngine {

    private static final Set<String> STRONG_COPYLEFT = Set.of(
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
        if (!isCompatibleExpression(spdx, projectLicense, distributionMode)) {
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
        if (offline) {
            return Optional.empty();
        }
        Optional<String> fetched = remoteFetcher.apply(pkg);
        fetched.filter(s -> !s.isBlank()).ifPresent(spdx -> cache.putLicense(pkg, spdx));
        return fetched;
    }

    /**
     * Evaluates SPDX OR / AND / WITH compound expressions.
     * OR succeeds if ANY alternative is compatible; AND requires ALL terms to be compatible.
     */
    boolean isCompatibleExpression(String expression, String projectLicense, DistributionMode mode) {
        String cleaned = stripOuterParens(expression.trim());

        List<String> orBranches = splitTopLevel(cleaned, "OR");
        if (orBranches.size() > 1) {
            return orBranches.stream().anyMatch(branch -> isCompatibleExpression(branch, projectLicense, mode));
        }

        List<String> andTerms = splitTopLevel(cleaned, "AND");
        if (andTerms.size() > 1) {
            return andTerms.stream().allMatch(term -> isCompatibleExpression(term, projectLicense, mode));
        }

        int withIdx = cleaned.toUpperCase(Locale.ROOT).indexOf(" WITH ");
        if (withIdx > 0) {
            String exception = cleaned.substring(withIdx + 6).trim().toUpperCase(Locale.ROOT);
            if (exception.contains("CLASSPATH") || exception.contains("LLVM") || exception.contains("AUTOCONF")) {
                return true;
            }
            cleaned = cleaned.substring(0, withIdx).trim();
        }

        return isSingleLicenseCompatible(cleaned, projectLicense, mode);
    }

    private boolean isSingleLicenseCompatible(String license, String projectLicense, DistributionMode mode) {
        String depLic = license.toUpperCase(Locale.ROOT);
        String projLic = projectLicense.toUpperCase(Locale.ROOT);

        if (PERMISSIVE.contains(depLic) || depLic.equals(projLic)) {
            return true;
        }

        boolean isProprietary = projLic.contains("PROPRIETARY") || PERMISSIVE.contains(projLic);
        if (!isProprietary) {
            return true;
        }

        if (mode == DistributionMode.DISTRIBUTED_BINARY && STRONG_COPYLEFT.contains(depLic)) {
            return false;
        }

        if (mode == DistributionMode.NETWORK_SERVICE && NETWORK_COPYLEFT.contains(depLic)) {
            return false;
        }

        return true;
    }

    private String stripOuterParens(String expr) {
        String s = expr;
        while (s.startsWith("(") && s.endsWith(")") && matchingCloseIndex(s) == s.length() - 1) {
            s = s.substring(1, s.length() - 1).trim();
        }
        return s;
    }

    private int matchingCloseIndex(String s) {
        int depth = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '(') depth++;
            else if (c == ')') {
                depth--;
                if (depth == 0) return i;
            }
        }
        return -1;
    }

    private List<String> splitTopLevel(String expr, String operator) {
        List<String> parts = new ArrayList<>();
        String upper = expr.toUpperCase(Locale.ROOT);
        String token = " " + operator + " ";
        int depth = 0;
        int start = 0;

        for (int i = 0; i < expr.length(); i++) {
            char c = expr.charAt(i);
            if (c == '(') depth++;
            else if (c == ')') depth--;
            else if (depth == 0 && upper.startsWith(token, i)) {
                parts.add(expr.substring(start, i).trim());
                i += token.length() - 1;
                start = i + 1;
            }
        }
        parts.add(expr.substring(start).trim());
        return parts;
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
                String encodedName = URLEncoder.encode(pkg.name(), StandardCharsets.UTF_8);
                URI uri;
                if ("npm".equals(eco)) {
                    uri = URI.create("https://registry.npmjs.org/" + encodedName + "/" + pkg.version());
                } else if ("pypi".equals(eco)) {
                    uri = URI.create("https://pypi.org/pypi/" + encodedName + "/" + pkg.version() + "/json");
                } else {
                    return Optional.empty();
                }

                HttpRequest request = HttpRequest.newBuilder(uri)
                        .timeout(Duration.ofSeconds(5))
                        .GET()
                        .build();
                HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
                if (response.statusCode() != 200) {
                    return Optional.empty();
                }

                JsonNode root = mapper.readTree(response.body());
                if ("npm".equals(eco)) {
                    JsonNode lic = root.get("license");
                    if (lic == null || lic.isNull()) return Optional.empty();
                    return Optional.of(lic.isTextual() ? lic.asText() : lic.path("type").asText(""));
                } else {
                    String lic = root.path("info").path("license").asText("").trim();
                    return lic.isEmpty() ? Optional.empty() : Optional.of(lic);
                }
            } catch (Exception e) {
                return Optional.empty();
            }
        };
    }
}