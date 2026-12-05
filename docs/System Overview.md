# 2. System Overview

## 2.1 Project scope

yztr (Yazılım Tedarik Zinciri Risk Tarayıcısı, Software Supply Chain Risk Scanner) runs as a command-line tool and GitHub Action for reviewing dependency changes between two Git refs. It reads npm `package-lock.json`, PyPI `poetry.lock`, `uv.lock` and pinned `requirements.txt`, and CycloneDX JSON SBOMs for Maven. The scanner flags known vulnerabilities, license incompatibilities, and look-alike or missing npm and PyPI packages.

The CLI produces JSON and Markdown and returns `0` for a pass, `1` for a policy block, or `2` for a tool or input error. The GitHub workflow publishes or updates a single marked PR comment. It writes the report to the job summary for fork PRs and permission errors (HTTP 403).

## 2.2 Architecture

The root `pom.xml` builds Java packages from `src/`, tests from `test/`, and package-name snapshots from `resources/`. Maven packages them as a single executable `target/yztr.jar`. The CLI is the entry point for a layered scan pipeline. The orchestrator runs the checks, the risk engines use shared models and metadata clients, and the policy and report components evaluate and render their findings.

![Layered component diagram for yztr](diagrams/component-diagram.png)

*Figure 1. yztr component diagram. [Editable diagram](diagrams/component-diagram.svg)*

| Component | Path | Responsibility | Requirements |
| --- | --- | --- | --- |
| GitHub integration | `.github/workflows/ci.yml`, `action.yml` | A read-only build job runs the scan. A separate job publishes the report using PR write access. The composite action runs a built CLI with explicit file paths. | FR-8.1 |
| CLI | `src/cli/` | Validates arguments and Git refs and returns the exit code. | FR-7.1 |
| Orchestrator | `src/orchestrator/` | Selects parsers, coordinates the scan, and combines findings. | |
| Parsers | `src/parser/` | Read dependency files and the licenses declared in npm lockfiles or CycloneDX SBOMs. Shared readers load JSON metadata and YAML policy. | FR-1.1, FR-1.2 |
| Diff analyzer | `src/diff/` | Reads committed Git blobs and classifies added, removed, upgraded, downgraded, and unchanged versions. It pairs remaining installed versions newest to newest and uses SemVer, PEP 440, or Maven version ordering. | FR-2.1 |
| Vulnerability engine | `src/vuln/` | Queries all OSV pages, joins advisory aliases, and classifies available CVSS scores. When there is no valid score it uses the advisory label or HIGH if the label is absent or unrecognized. | UC-1, FR-3.1 |
| License engine | `src/license/` | Checks SPDX declarations against built-in compatibility rules for the project license and distribution mode. Missing metadata is reported as UNKNOWN. Unverified SPDX expressions require review. | UC-2, FR-4.1, FR-4.2 |
| Typosquatting engine | `src/typosquat/` | Checks added npm and PyPI packages against bundled name snapshots and warns on an online registry HTTP 404. | UC-3, FR-5.1, FR-5.2 |
| Policy engine | `src/policy/` | Applies suppressions before classifying findings as BLOCK, WARN, or INFO. | UC-4, FR-6.1, FR-7.1 |
| Report generator | `src/report/` | Produces sorted JSON and Markdown carrying each finding’s policy decision. | FR-8.1, NFR-4 |
| Models and local cache | `src/core/`, `src/cache/` | Define shared records and persist OSV payloads and resolved SPDX licenses in embedded H2. | NFR-1, NFR-4 |

1. The CLI validates both refs and accepts explicit `--files` or discovers supported paths with `--changed-files`.
2. The orchestrator loads `yztr-policy.yml`, parses the dependency files at each ref, and records parser warnings such as unpinned entries in `requirements.txt`.
3. OSV and license checks run for added, upgraded, and downgraded dependencies. The license engine can use an SPDX identifier or expression declared in an npm lockfile or CycloneDX SBOM. Typosquatting and registry existence checks cover newly introduced npm and PyPI package names.
4. The policy engine first applies the matching suppression through its expiry date in UTC and records its expiry and any reason. It applies `block_threshold` before `warn_threshold` for the remaining findings. Unsuppressed findings below both thresholds remain visible as INFO.
5. The report generator renders JSON and Markdown. With `--json-out` or `--md-out` the CLI saves the corresponding report. When `--md-out` is omitted the CLI prints Markdown. The GitHub workflow records the gate status, attaches the full reports, and grants comment write access only to the publishing job. The gate reads the policy from the target branch, including the earlier extensionless filename during migration. It uses default settings if that branch has no policy file.

The CLI delegates scanning to the orchestrator. Vulnerability, license, and name engines run independently and return findings for the policy engine. The shared models in `src/core/` include the version ordering used by the parsers, diff, and OSV integration.

Online requests use package identifiers and version information for public metadata lookups. Offline scans reuse cached advisory and license metadata, compare names against the bundled lists, and skip registry existence checks. The same inputs, metadata, and suppression date produce the same JSON.

## 2.3 Technology and bundled data

| Area | Technology |
| --- | --- |
| Runtime and build | Java 21, Maven, Maven Shade |
| CLI and readers | picocli, Jackson JSON and YAML, Tomlj for Poetry and uv locks, in-project npm and SBOM readers, and Maven version ordering |
| CVSS classification | CVSS Calculator for OSV CVSS 2.0, 3.x, and 4.0 vectors |
| Network and storage | JDK `HttpClient`, OSV and public registry APIs, embedded H2 |
| Testing | JUnit 5, JDK `HttpServer` fixtures, injected registry checks, and JaCoCo |
| GitHub | Git CLI, GitHub Actions, GitHub REST API |

The offline name lists contain 15,000 unique names per ecosystem. The scanner uses adjacent transpositions as one edit, caps distance at one for reference names shorter than four characters, and otherwise uses a maximum of two. It picks the lexicographically first normalized name when the closest matches tie. PyPI names are normalized according to PEP 503.

- `resources/top-npm.txt` contains the top 15,000 names by monthly downloads in the Ecosyste.ms npm index, retrieved 3 December 2026. The names-only snapshot is distributed under CC BY-SA 4.0. [Ecosyste.ms data and license](https://packages.ecosyste.ms/open-data)
- `resources/top-pypi.txt` contains the first 15,000 projects by 30-day downloads from the Top PyPI Packages data updated 1 December 2026. [Top PyPI Packages](https://hugovk.dev/top-pypi-packages/)
