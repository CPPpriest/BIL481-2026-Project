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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Coordinates the end-to-end supply chain risk scan pipeline across all engines.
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

        for (String relativePath : lockfilePaths) {
            LockfileParser parser = resolveParser(relativePath)
                    .orElseThrow(() -> new IllegalArgumentException("Unsupported lockfile: " + relativePath));

            diffAnalyzer.readFileAtRef(repoDir, headRef, relativePath)
                    .ifPresent(content -> allFindings.addAll(parser.collectWarnings(content)));

            Map<PackageId, ChangeType> diff = diffAnalyzer.diffLockfile(
                    repoDir, baseRef, headRef, relativePath, parser);

            for (Map.Entry<PackageId, ChangeType> entry : diff.entrySet()) {
                ChangeType change = entry.getValue();
                if (change == ChangeType.ADDED || change == ChangeType.UPGRADED || change == ChangeType.DOWNGRADED) {
                    changedPackages.add(entry.getKey());
                }
            }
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
                    pkg, Optional.empty(), mode, policyConfig.projectLicense(), offline));
        }

        // 3. Typosquatting & slopsquatting analysis (UC-3)
        allFindings.addAll(typosquattingEngine.analyze(targets, policyConfig.typosquatThreshold(), offline));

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