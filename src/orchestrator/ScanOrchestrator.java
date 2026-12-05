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
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Coordinates the supply chain risk scan. Reads both lockfile snapshots from Git.
 * Version changes go to the vulnerability and license engines. New package names
 * also go to the typosquatting engine, and declared licenses go to the license engine.
 */
public class ScanOrchestrator {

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

    public List<String> findChangedLockfiles(Path repoDir, String baseCommit, String headCommit) {
        return diffAnalyzer.changedPaths(repoDir, baseCommit, headCommit).stream()
                .filter(path -> resolveParser(path).isPresent())
                .toList();
    }

    public ScanResult runDiffScan(
            Path repoDir,
            String baseRef,
            String headRef,
            List<String> lockfilePaths,
            Path policyPath,
            boolean offline) {

        PolicyConfig policyConfig = policyEngine.loadPolicy(policyPath);
        List<Finding> allFindings = new ArrayList<>();
        Set<PackageId> changedPackages = new LinkedHashSet<>();
        Set<PackageId> addedPackages = new LinkedHashSet<>();
        Map<PackageId, String> declaredLicenses = new LinkedHashMap<>();

        for (String relativePath : lockfilePaths) {
            LockfileParser parser = resolveParser(relativePath)
                    .orElseThrow(() -> new IllegalArgumentException("Unsupported lockfile: " + relativePath));

            Optional<String> base = diffAnalyzer.readFileAtRef(repoDir, baseRef, relativePath);
            Optional<String> head = diffAnalyzer.readFileAtRef(repoDir, headRef, relativePath);
            if (base.isEmpty() && head.isEmpty()) {
                throw new IllegalArgumentException("Dependency file is missing from both Git refs: " + relativePath);
            }
            head.ifPresent(content -> {
                allFindings.addAll(parser.collectWarnings(relativePath, content));
                parser.declaredLicenses(content).forEach((pkg, license) ->
                        declaredLicenses.merge(pkg, license, (first, next) -> first.equals(next) ? first : ""));
            });

            List<PackageId> basePackages = base.map(text -> parser.parse(relativePath, text)).orElse(List.of());
            List<PackageId> headPackages = head.map(text -> parser.parse(relativePath, text)).orElse(List.of());
            Set<String> baseNames = new LinkedHashSet<>();
            basePackages.forEach(pkg -> baseNames.add(DiffAnalyzer.packageKey(pkg)));
            Map<PackageId, ChangeType> diff = diffAnalyzer.computeDiff(basePackages, headPackages);

            for (Map.Entry<PackageId, ChangeType> entry : diff.entrySet()) {
                ChangeType change = entry.getValue();
                if (change == ChangeType.ADDED || change == ChangeType.UPGRADED || change == ChangeType.DOWNGRADED) {
                    changedPackages.add(entry.getKey());
                }
                if (change == ChangeType.ADDED && !baseNames.contains(DiffAnalyzer.packageKey(entry.getKey()))) {
                    addedPackages.add(entry.getKey());
                }
            }
        }

        List<PackageId> targets = changedPackages.stream()
                .filter(pkg -> pkg.hasRegistryName() && pkg.hasResolvedVersion())
                .toList();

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

        // 3. Typosquatting & slopsquatting analysis (UC-3)
        allFindings.addAll(typosquattingEngine.analyze(
                List.copyOf(addedPackages), policyConfig.typosquatThreshold(), offline));

        // 4. Policy thresholds & time-bounded suppressions (UC-4)
        List<Finding> uniqueFindings = List.copyOf(new LinkedHashSet<>(allFindings));
        PolicyResult policyResult = policyEngine.evaluate(uniqueFindings, policyConfig, LocalDate.now(clock));

        // 5. Deterministic JSON & PR Markdown reports
        String jsonReport = reportGenerator.generateJson(policyResult);
        String markdownReport = reportGenerator.generateMarkdown(policyResult);

        return new ScanResult(policyResult, jsonReport, markdownReport);
    }

    private Optional<LockfileParser> resolveParser(String relativePath) {
        return parsers.stream().filter(p -> p.supports(relativePath)).findFirst();
    }
}