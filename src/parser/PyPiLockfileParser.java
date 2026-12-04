package parser;

import core.Finding;
import core.PackageId;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Parses Python requirements.txt, poetry.lock, and uv.lock files into PyPI PackageId lists.
 * Emits FR-1.2 warnings for unpinned entries in requirements.txt.
 *
 * <p>A requirements.txt entry counts as pinned only when it has an exact {@code ==} or {@code ===}
 * version without wildcards. Unpinned entries (version ranges, bare names, {@code name @ url}
 * references, local paths) are not returned by {@link #parse(String)}, because there is no single
 * version to scan; {@link #collectWarnings(String)} reports each of them instead. In poetry.lock
 * and uv.lock, the project itself and packages from Git, URL, path or editable sources are
 * skipped, since they do not come from a package index.
 */
public class PyPiLockfileParser implements LockfileParser {

    private static final String ECOSYSTEM = "PyPI";
    private static final Comparator<PackageId> ORDER =
            Comparator.comparing(PackageId::name).thenComparing(PackageId::version);

    /** PEP 508 project name, optional extras, then the rest of the requirement. */
    private static final Pattern REQUIREMENT = Pattern.compile(
            "^([A-Za-z0-9](?:[A-Za-z0-9._-]*[A-Za-z0-9])?)\\s*(?:\\[[^\\]]*\\])?\\s*(.*)$");
    private static final Pattern EXACT_SPECIFIER = Pattern.compile("^(?:===|==)\\s*([^\\s*,;]+)$");
    private static final Pattern TOML_STRING = Pattern.compile("^([A-Za-z0-9_-]+)\\s*=\\s*([\"'])(.*?)\\2\\s*(?:#.*)?$");
    private static final Pattern TOML_INLINE_TABLE = Pattern.compile("^source\\s*=\\s*\\{(.*)\\}\\s*(?:#.*)?$");
    private static final Set<String> NON_INDEX_SOURCES = Set.of("git", "url", "path", "directory", "file", "editable", "virtual");

    @Override
    public boolean supports(String fileName) {
        if (fileName == null) {
            return false;
        }
        String lower = fileName.toLowerCase(Locale.ROOT);
        return lower.endsWith("requirements.txt")
                || lower.endsWith("poetry.lock")
                || lower.endsWith("uv.lock");
    }

    @Override
    public List<PackageId> parse(String content) {
        if (content == null || content.isBlank()) {
            return List.of();
        }
        Set<PackageId> packages = new TreeSet<>(ORDER);
        if (isTomlLock(content)) {
            parseTomlLock(content, packages);
        } else {
            for (String line : requirementLines(content)) {
                Requirement req = Requirement.parse(line);
                if (req.pinnedVersion() != null) {
                    packages.add(new PackageId(ECOSYSTEM, req.name(), req.pinnedVersion()));
                }
            }
        }
        return List.copyOf(packages);
    }

    @Override
    public List<Finding> collectWarnings(String content) {
        if (content == null || content.isBlank() || isTomlLock(content)) {
            return List.of();
        }
        List<Finding> warnings = new ArrayList<>();
        Set<String> seen = new TreeSet<>();
        for (String line : requirementLines(content)) {
            Requirement req = Requirement.parse(line);
            if (req.pinnedVersion() != null || !seen.add(req.name().toLowerCase(Locale.ROOT))) {
                continue;
            }
            warnings.add(new Finding(
                    "UNPINNED-" + req.name().toLowerCase(Locale.ROOT),
                    new PackageId(ECOSYSTEM, req.name(), "UNPINNED"),
                    "PARSER",
                    "WARN",
                    "Dependency '" + req.name() + "' is not strictly pinned with '==' in requirements.txt (FR-1.2)."
            ));
        }
        return warnings;
    }

    private static boolean isTomlLock(String content) {
        return content.contains("[[package]]");
    }

    // ---------------------------------------------------------------- requirements.txt

    /**
     * Returns the requirement lines: continuation lines joined, comments removed, and
     * blank lines and pip options ({@code -r}, {@code -e}, {@code --index-url}, ...) skipped.
     */
    private static List<String> requirementLines(String content) {
        List<String> lines = new ArrayList<>();
        StringBuilder logical = new StringBuilder();
        for (String raw : content.split("\\R", -1)) {
            String line = stripComment(raw);
            if (line.endsWith("\\")) {
                logical.append(line, 0, line.length() - 1).append(' ');
                continue;
            }
            logical.append(line);
            String joined = logical.toString().trim();
            logical.setLength(0);
            if (!joined.isEmpty() && !joined.startsWith("-")) {
                lines.add(joined);
            }
        }
        return lines;
    }

    /** Removes a comment: '#' at the start of a line or after whitespace (a URL fragment like #egg= stays). */
    private static String stripComment(String line) {
        for (int i = 0; i < line.length(); i++) {
            if (line.charAt(i) == '#' && (i == 0 || Character.isWhitespace(line.charAt(i - 1)))) {
                return line.substring(0, i).stripTrailing();
            }
        }
        return line.stripTrailing();
    }

    /** A requirements.txt entry; {@code pinnedVersion} is null when the entry is not pinned. */
    private record Requirement(String name, String pinnedVersion) {

        static Requirement parse(String line) {
            Matcher m = REQUIREMENT.matcher(line);
            if (!m.matches()) {
                // A local path, archive or URL without a project name.
                return new Requirement(line.split("\\s+")[0], null);
            }
            String rest = m.group(2);
            int marker = rest.indexOf(';');
            if (marker >= 0) {
                rest = rest.substring(0, marker); // environment marker
            }
            int option = rest.indexOf(" --");
            if (option >= 0) {
                rest = rest.substring(0, option); // per-requirement options such as --hash
            }
            rest = rest.trim();
            if (rest.startsWith("--")) {
                rest = "";
            }
            String pinned = null;
            if (!rest.startsWith("@")) { // "name @ url" is a direct reference, never pinned
                for (String specifier : rest.split(",")) {
                    Matcher exact = EXACT_SPECIFIER.matcher(specifier.trim());
                    if (exact.matches()) {
                        pinned = exact.group(1);
                        break;
                    }
                }
            }
            return new Requirement(m.group(1), pinned);
        }
    }

    // ---------------------------------------------------------------- poetry.lock and uv.lock

    private void parseTomlLock(String content, Set<PackageId> target) {
        PackageBlock current = null;
        String section = "";
        for (String raw : content.split("\\R")) {
            String line = raw.trim();
            if (line.startsWith("[")) {
                if ("[[package]]".equals(line)) {
                    addIfIndexed(current, target);
                    current = new PackageBlock();
                    section = "package";
                } else {
                    section = line.replaceAll("[\\[\\]\\s]", "");
                    if (!section.startsWith("package.")) {
                        addIfIndexed(current, target);
                        current = null; // a top-level table such as [metadata] ends the package
                    }
                }
                continue;
            }
            if (current == null) {
                continue;
            }
            if ("package".equals(section)) {
                Matcher kv = TOML_STRING.matcher(line);
                if (kv.matches()) {
                    switch (kv.group(1)) {
                        case "name" -> current.name = kv.group(3).trim();
                        case "version" -> current.version = kv.group(3).trim();
                        default -> { }
                    }
                    continue;
                }
                Matcher source = TOML_INLINE_TABLE.matcher(line);
                if (source.matches()) {
                    // uv.lock: source = { registry = "..." } or { editable = "." }, { git = "..." }, ...
                    String firstKey = source.group(1).trim().split("[\\s=]", 2)[0];
                    current.fromIndex = !NON_INDEX_SOURCES.contains(firstKey);
                }
            } else if ("package.source".equals(section)) {
                // poetry.lock: [package.source] type = "git" | "directory" | "file" | "url" | "legacy"
                Matcher kv = TOML_STRING.matcher(line);
                if (kv.matches() && "type".equals(kv.group(1))) {
                    current.fromIndex = !NON_INDEX_SOURCES.contains(kv.group(3).trim());
                }
            }
        }
        addIfIndexed(current, target);
    }

    private static void addIfIndexed(PackageBlock block, Set<PackageId> target) {
        if (block != null && block.fromIndex
                && block.name != null && !block.name.isEmpty()
                && block.version != null && !block.version.isEmpty()) {
            target.add(new PackageId(ECOSYSTEM, block.name, block.version));
        }
    }

    private static final class PackageBlock {
        private String name;
        private String version;
        private boolean fromIndex = true;
    }
}
