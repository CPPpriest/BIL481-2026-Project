package orchestrator;

import core.ChangeType;
import core.Finding;
import core.PackageId;
import core.PolicyConfig;
import core.PolicyResult;
import core.ScanResult;
import diff.DiffAnalyzer;
import license.LicenseEngine;
import parser.LockfileParser;
import policy.PolicyEngine;
import report.ReportGenerator;
import typosquat.TyposquattingEngine;
import vuln.VulnerabilityEngine;

import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * Coordinates the end-to-end supply chain risk scan pipeline across all engines.
 *
 * <p>For each lockfile, the base and head snapshots are read once with {@code git show}, parsed
 * and diffed. Added, upgraded and downgraded packages go through the vulnerability and license
 * engines; added packages also go through the typosquatting engine, since an upgrade does not
 * introduce a new name (UC-3). Licenses declared in the head lockfile or SBOM are passed to the
 * license engine.
 */
public class ScanOrchestrator {

    private static final Comparator<PackageId> PACKAGE_ORDER = Comparator
            .comparing((PackageId p) -> p.ecosystem().toLowerCase(Locale.ROOT))
            .thenComparing(PackageId::name)
            .thenComparing(PackageId::version);

    private final List<LockfileParser> parsers;
    private final DiffAnalyzer diffAnalyzer;
    private final VulnerabilityEngine vulnerabilityEngine;
    private final LicenseEngine licenseEngine;
    private final TyposquattingEngine typosquattingEngine;
    private final PolicyEngine policyEngine;
    private final ReportGenerator reportGenerator;
    private final Clock clock;

    public ScanOrchestrator(
            List<LockfileParser> parsers,
            DiffAnalyzer diffAnalyzer,
            VulnerabilityEngine vulnerabilityEngine,
            LicenseEngine licenseEngine,
            TyposquattingEngine typosquattingEngine,
            PolicyEngine policyEngine,
            ReportGenerator reportGenerator,
            Clock clock) {
        this.parsers = List.copyOf(Objects.requireNonNull(parsers));
        this.diffAnalyzer = Objects.requireNonNull(diffAnalyzer);
        this.vulnerabilityEngine = Objects.requireNonNull(vulnerabilityEngine);
        this.licenseEngine = Objects.requireNonNull(licenseEngine);
        this.typosquattingEngine = Objects.requireNonNull(typosquattingEngine);
        this.policyEngine = Objects.requireNonNull(policyEngine);
        this.reportGenerator = Objects.requireNonNull(reportGenerator);
        this.clock = Objects.requireNonNull(clock);
    }

    /**
     * Scans the dependency changes between two Git refs.
     *
     * @throws IllegalArgumentException for an unsupported lockfile, a malformed lockfile, an unknown
     *         Git ref or an invalid distribution mode (the CLI reports these with exit code 2)
     */
    public ScanResult runDiffScan(
            Path repoDir,
            String baseRef,
            String headRef,
            List<String> lockfilePaths,
            Path policyPath,
            boolean offline) {

        PolicyConfig policyConfig = policyEngine.loadPolicy(policyPath);
        List<Finding> allFindings = new ArrayList<>();
        Set<PackageId> changedPackages = new TreeSet<>(PACKAGE_ORDER);
        Set<PackageId> addedPackages = new TreeSet<>(PACKAGE_ORDER);
        Map<PackageId, String> declaredLicenses = new HashMap<>();

        for (String relativePath : lockfilePaths) {
            LockfileParser parser = resolveParser(relativePath)
                    .orElseThrow(() -> new IllegalArgumentException("Unsupported lockfile: " + relativePath));

            Optional<String> baseContent = diffAnalyzer.readFileAtRef(repoDir, baseRef, relativePath);
            Optional<String> headContent = diffAnalyzer.readFileAtRef(repoDir, headRef, relativePath);

            headContent.ifPresent(content -> {
                allFindings.addAll(parser.collectWarnings(content));
                parser.declaredLicenses(content).forEach(declaredLicenses::putIfAbsent);
            });

            Map<PackageId, ChangeType> diff = diffAnalyzer.computeDiff(
                    baseContent.map(parser::parse).orElse(List.of()),
                    headContent.map(parser::parse).orElse(List.of()));

            diff.forEach((pkg, change) -> {
                switch (change) {
                    case ADDED -> {
                        changedPackages.add(pkg);
                        addedPackages.add(pkg);
                    }
                    case UPGRADED, DOWNGRADED -> changedPackages.add(pkg);
                    default -> { }
                }
            });
        }

        List<PackageId> targets = List.copyOf(changedPackages);

        // 1. Vulnerability analysis (UC-1)
        for (PackageId pkg : targets) {
            allFindings.addAll(vulnerabilityEngine.evaluate(pkg, offline));
        }

        // 2. License compatibility analysis (UC-2)
        LicenseEngine.DistributionMode mode = LicenseEngine.DistributionMode.valueOf(policyConfig.distributionMode());
        for (PackageId pkg : targets) {
            allFindings.addAll(licenseEngine.evaluate(
                    pkg, Optional.ofNullable(declaredLicenses.get(pkg)), mode, policyConfig.projectLicense(), offline));
        }

        // 3. Typosquatting & slopsquatting analysis of newly introduced names (UC-3)
        allFindings.addAll(typosquattingEngine.analyze(
                List.copyOf(addedPackages), policyConfig.typosquatThreshold(), offline));

        // 4. Policy thresholds & time-bounded suppressions (UC-4)
        PolicyResult policyResult = policyEngine.evaluate(allFindings, policyConfig, LocalDate.now(clock));

        // 5. Deterministic JSON & PR Markdown reports
        String jsonReport = reportGenerator.generateJson(policyResult);
        String markdownReport = reportGenerator.generateMarkdown(policyResult);

        return new ScanResult(policyResult, jsonReport, markdownReport);
    }

    private Optional<LockfileParser> resolveParser(String relativePath) {
        return parsers.stream().filter(p -> p.supports(relativePath)).findFirst();
    }
}
