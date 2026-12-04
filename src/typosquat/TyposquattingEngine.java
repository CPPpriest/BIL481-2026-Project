package typosquat;

import core.Finding;
import core.PackageId;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;

/**
 * Detects typosquatting (CRITICAL) and slopsquatting / non-existent registry packages (WARN)
 * for npm and PyPI dependencies, skipping Maven coordinates (UC-3, FR-5.1).
 */
public class TyposquattingEngine {

    private static final int SNAPSHOT_SIZE = 15_000;

    private final Set<String> topNpmPackages;
    private final Set<String> topPypiPackages;
    private final Predicate<PackageId> registryExistsChecker;
    private final DistanceCalculator distanceCalculator;

    public TyposquattingEngine() {
        this(
                loadResourceList("/top-npm.txt"),
                loadResourceList("/top-pypi.txt"),
                defaultRegistryExistsChecker()
        );
    }

    /**
     * Test-friendly constructor with injectable popular package lists and registry check.
     */
    public TyposquattingEngine(
            Set<String> topNpmPackages,
            Set<String> topPypiPackages,
            Predicate<PackageId> registryExistsChecker) {
        this.topNpmPackages = sortedNames(topNpmPackages, "npm");
        this.topPypiPackages = sortedNames(topPypiPackages, "pypi");
        this.registryExistsChecker = Objects.requireNonNull(registryExistsChecker);
        this.distanceCalculator = new DistanceCalculator();
    }

    public List<Finding> analyze(List<PackageId> packages, double maxDistanceThreshold, boolean offline) {
        List<Finding> findings = new ArrayList<>();
        Map<String, Boolean> exists = new HashMap<>();

        for (PackageId pkg : packages) {
            String eco = pkg.ecosystem().toLowerCase(Locale.ROOT);
            if (!pkg.hasRegistryName() || (!"npm".equals(eco) && !"pypi".equals(eco))) {
                continue;
            }

            Set<String> popularSet = switch (eco) {
                case "npm" -> topNpmPackages;
                case "pypi" -> topPypiPackages;
                default -> Set.of();
            };

            String candidate = pkg.normalizedName();
            if (!offline && !exists.computeIfAbsent(eco + ":" + candidate, key -> registryExistsChecker.test(pkg))) {
                findings.add(new Finding(
                        "SLOPSQUAT-" + candidate,
                        pkg,
                        "TYPOSQUATTING",
                        "WARN",
                        "Package '" + pkg.name() + "' returned HTTP 404 from " + pkg.ecosystem()
                                + " registry (potential slopsquatting / hallucinated dependency)."
                ));
            }

            if (popularSet.contains(candidate)) {
                continue;
            }

            String closestMatch = null;
            int minDistance = (int) Math.min(2, maxDistanceThreshold) + 1;

            for (String popular : popularSet) {
                int allowedDistance = Math.min(popular.length() < 4 ? 1 : 2, minDistance - 1);
                if (allowedDistance < 1) {
                    break;
                }
                int distance = distanceCalculator.calculateWithin(candidate, popular, allowedDistance);
                if (distance <= allowedDistance) {
                    minDistance = distance;
                    closestMatch = popular;
                }
            }

            if (closestMatch != null) {
                findings.add(new Finding(
                        "TYPOSQUAT-" + candidate,
                        pkg,
                        "TYPOSQUATTING",
                        "CRITICAL",
                        "Package '" + pkg.name() + "' closely resembles popular package '" + closestMatch
                                + "' (edit distance=" + minDistance + ")."
                ));
            }
        }

        return findings;
    }

    private static Set<String> sortedNames(Set<String> names, String ecosystem) {
        Set<String> sorted = new TreeSet<>();
        for (String name : names) {
            sorted.add(PackageId.normalizeName(ecosystem, name));
        }
        return sorted;
    }

    private static Set<String> loadResourceList(String resourcePath) {
        Set<String> names = new LinkedHashSet<>();
        try (InputStream in = TyposquattingEngine.class.getResourceAsStream(resourcePath)) {
            if (in == null) {
                throw new IllegalStateException("Missing bundled package list: " + resourcePath);
            }
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    String trimmed = line.trim().toLowerCase(Locale.ROOT);
                    if (!trimmed.isEmpty() && !trimmed.startsWith("#")) {
                        names.add(trimmed);
                    }
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("Failed to load popular package list: " + resourcePath, e);
        }
        if (names.size() != SNAPSHOT_SIZE) {
            throw new IllegalStateException("Unexpected number of names in " + resourcePath);
        }
        return names;
    }

    private static Predicate<PackageId> defaultRegistryExistsChecker() {
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
        return pkg -> {
            try {
                String eco = pkg.ecosystem().toLowerCase(Locale.ROOT);
                String encoded = URLEncoder.encode(pkg.normalizedName(), StandardCharsets.UTF_8);
                URI uri;
                if ("npm".equals(eco)) {
                    uri = URI.create("https://registry.npmjs.org/" + encoded);
                } else if ("pypi".equals(eco)) {
                    uri = URI.create("https://pypi.org/pypi/" + encoded + "/json");
                } else {
                    return true;
                }

                HttpRequest req = HttpRequest.newBuilder(uri)
                        .timeout(Duration.ofSeconds(5))
                        .method("HEAD", HttpRequest.BodyPublishers.noBody())
                        .build();
                HttpResponse<Void> resp = client.send(req, HttpResponse.BodyHandlers.discarding());
                return resp.statusCode() != 404;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Registry lookup was interrupted.", e);
            } catch (IOException | IllegalArgumentException e) {
                return true;
            }
        };
    }
}