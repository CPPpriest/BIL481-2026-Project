package cli;

import picocli.CommandLine;
import picocli.CommandLine.Command;
import picocli.CommandLine.Option;
import cache.H2MetadataCache;
import core.ScanResult;
import diff.DiffAnalyzer;
import license.SpdxLicenseEngine;
import orchestrator.ScanOrchestrator;
import parser.CycloneDxParser;
import parser.NpmLockfileParser;
import parser.PyPiLockfileParser;
import policy.PolicyEngine;
import report.ReportGenerator;
import typosquat.TyposquattingEngine;
import vuln.OsvVulnerabilityEngine;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.concurrent.Callable;

/**
 * CLI entry point packaged into {@code target/yztr.jar} via maven-shade-plugin (FR-7.1).
 * Exit codes: 0 = pass, 1 = policy block, 2 = configuration or runtime tool error.
 */
@Command(
        name = "yztr",
        mixinStandardHelpOptions = true,
        version = "yztr 1.0.0",
        description = "Software Supply Chain Risk Scanner for PR dependency diffs.",
        subcommands = { CliMain.DiffCommand.class }
)
public class CliMain implements Runnable {

    public static void main(String[] args) {
        int exitCode = new CommandLine(new CliMain()).execute(args);
        System.exit(exitCode);
    }

    @Override
    public void run() {
        CommandLine.usage(this, System.out);
    }

    @Command(
            name = "diff",
            description = "Analyze dependency changes between two Git refs."
    )
    public static class DiffCommand implements Callable<Integer> {

        @Option(names = "--base", required = true, description = "Base Git ref (e.g., origin/main)")
        private String baseRef;

        @Option(names = "--head", required = true, description = "Head Git ref (e.g., HEAD)")
        private String headRef;

        @Option(names = "--repo", defaultValue = ".", description = "Path to Git repository root")
        private Path repoDir;

        @Option(names = "--files", required = true, split = ",",
                description = "Comma-separated lockfile paths relative to repo root")
        private List<String> lockfilePaths;

        @Option(names = "--policy", defaultValue = "yztr-policy.yml",
                description = "Path to yztr-policy.yml configuration file")
        private Path policyPath;

        @Option(names = "--offline", defaultValue = "false",
                description = "Disable outbound network calls and rely exclusively on local H2 cache")
        private boolean offline;

        @Option(names = "--cache-db", defaultValue = ".yztr-cache/metadata",
                description = "Path prefix for embedded H2 metadata cache database")
        private Path cacheDbPath;

        @Option(names = "--json-out", description = "Optional file path for deterministic JSON report")
        private Path jsonOut;

        @Option(names = "--md-out", description = "Optional file path for PR Markdown report")
        private Path markdownOut;

        @Override
        public Integer call() {
            try {
                H2MetadataCache cache = new H2MetadataCache(cacheDbPath);
                ScanOrchestrator orchestrator = new ScanOrchestrator(
                        List.of(new NpmLockfileParser(), new PyPiLockfileParser(), new CycloneDxParser()),
                        new DiffAnalyzer(),
                        new OsvVulnerabilityEngine(cache),
                        new SpdxLicenseEngine(cache),
                        new TyposquattingEngine(),
                        new PolicyEngine(),
                        new ReportGenerator(),
                        Clock.systemUTC()
                );

                ScanResult result = orchestrator.runDiffScan(
                        repoDir, baseRef, headRef, lockfilePaths, policyPath, offline);

                if (jsonOut != null) {
                    Files.writeString(jsonOut, result.jsonReport(), StandardCharsets.UTF_8);
                }
                if (markdownOut != null) {
                    Files.writeString(markdownOut, result.markdownReport(), StandardCharsets.UTF_8);
                } else {
                    System.out.println(result.markdownReport());
                }

                return result.policyResult().exitCode();
            } catch (PolicyEngine.PolicyConfigurationException | IllegalArgumentException e) {
                System.err.println("[yztr ERROR] Invalid configuration or input: " + e.getMessage());
                return 2;
            } catch (Exception e) {
                System.err.println("[yztr ERROR] Unexpected scanner failure: " + e.getMessage());
                return 2;
            }
        }
    }
}
