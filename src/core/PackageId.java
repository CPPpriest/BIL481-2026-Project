package core;

import java.util.Locale;
import java.util.regex.Pattern;

public record PackageId(String ecosystem, String name, String version) {

    public static final String UNPINNED = "UNPINNED";

    private static final Pattern PYPI_SEPARATORS = Pattern.compile("[-_.]+");
    private static final Pattern PYPI_NAME = Pattern.compile("[a-z0-9](?:[a-z0-9-]*[a-z0-9])?");
    private static final Pattern NPM_NAME = Pattern.compile("(?:@[a-z0-9][a-z0-9._~-]*/)?[a-z0-9_~][a-z0-9._~-]*");
    private static final Pattern MAVEN_NAME = Pattern.compile("[A-Za-z0-9_.-]+:[A-Za-z0-9_.-]+");
    private static final Pattern VERSION = Pattern.compile("[A-Za-z0-9][A-Za-z0-9.+_!~-]{0,127}");

    public String getFullName() {
        return ecosystem + ":" + name + "@" + version;
    }

    public String normalizedName() {
        return normalizeName(ecosystem, name);
    }

    public static String normalizeName(String ecosystem, String name) {
        String trimmed = name.trim();
        return switch (ecosystem.toLowerCase(Locale.ROOT)) {
            case "pypi", "python" -> PYPI_SEPARATORS.matcher(trimmed.toLowerCase(Locale.ROOT)).replaceAll("-");
            case "npm" -> trimmed.toLowerCase(Locale.ROOT);
            default -> trimmed;
        };
    }

    public boolean hasRegistryName() {
        if (name == null || name.length() > 255) {
            return false;
        }
        String normalized = normalizedName();
        return switch (ecosystem.toLowerCase(Locale.ROOT)) {
            case "npm" -> NPM_NAME.matcher(normalized).matches();
            case "pypi", "python" -> PYPI_NAME.matcher(normalized).matches();
            case "maven" -> MAVEN_NAME.matcher(normalized).matches();
            default -> false;
        };
    }

    public boolean hasResolvedVersion() {
        return version != null && !UNPINNED.equals(version) && VERSION.matcher(version).matches();
    }
}
