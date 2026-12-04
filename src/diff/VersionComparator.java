package diff;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Orders package versions with the rules of each ecosystem, so the diff can tell an
 * upgrade from a downgrade (FR-2.1).
 *
 * <ul>
 *   <li>npm: Semantic Versioning 2.0.0 (pre-releases sort before the release, build metadata is ignored).</li>
 *   <li>PyPI: PEP 440 (epochs, {@code .devN} &lt; {@code aN} &lt; {@code bN} &lt; {@code rcN} &lt; release
 *       &lt; {@code .postN}, local versions).</li>
 *   <li>Maven and any other ecosystem: Maven's ordering ({@code alpha} &lt; {@code beta} &lt; {@code milestone}
 *       &lt; {@code rc} &lt; {@code snapshot} &lt; release &lt; {@code sp}).</li>
 * </ul>
 *
 * A version that does not follow its ecosystem's syntax is compared with the Maven rules, which
 * accept any string, so {@link #compare} never throws for non-null input.
 */
public final class VersionComparator {

    private static final Pattern SEMVER = Pattern.compile(
            "^[v=]?\\s*(\\d+)(?:\\.(\\d+))?(?:\\.(\\d+))?(?:-([0-9A-Za-z.-]+))?(?:\\+[0-9A-Za-z.-]+)?$");

    private static final Pattern PEP440 = Pattern.compile(
            "^v?(?:(\\d+)!)?(\\d+(?:\\.\\d+)*)"
                    + "(?:[-_.]?(a|b|c|rc|alpha|beta|pre|preview)[-_.]?(\\d+)?)?"
                    + "(?:-(\\d+)|[-_.]?(post|rev|r)[-_.]?(\\d+)?)?"
                    + "(?:[-_.]?(dev)[-_.]?(\\d+)?)?"
                    + "(?:\\+([a-z0-9]+(?:[-_.][a-z0-9]+)*))?$",
            Pattern.CASE_INSENSITIVE);

    /** Maven qualifier ranks; the empty string stands for a release. Unknown qualifiers rank after "sp". */
    private static final Map<String, Integer> MAVEN_QUALIFIERS = Map.ofEntries(
            Map.entry("alpha", 0), Map.entry("a", 0),
            Map.entry("beta", 1), Map.entry("b", 1),
            Map.entry("milestone", 2), Map.entry("m", 2),
            Map.entry("rc", 3), Map.entry("cr", 3),
            Map.entry("snapshot", 4),
            Map.entry("", 5), Map.entry("ga", 5), Map.entry("final", 5), Map.entry("release", 5),
            Map.entry("sp", 6));
    private static final int MAVEN_RELEASE_RANK = 5;
    private static final int MAVEN_UNKNOWN_RANK = 7;

    private VersionComparator() {
    }

    /**
     * Compares two versions of a package in the given ecosystem.
     *
     * @return a negative number if {@code v1} is older, zero if both name the same version,
     *         a positive number if {@code v1} is newer
     */
    public static int compare(String ecosystem, String v1, String v2) {
        String a = v1.trim();
        String b = v2.trim();
        if (a.equals(b)) {
            return 0;
        }
        String eco = ecosystem == null ? "" : ecosystem.toLowerCase(Locale.ROOT);
        Integer result = switch (eco) {
            case "npm" -> compareSemver(a, b);
            case "pypi" -> comparePep440(a, b);
            default -> null;
        };
        return result != null ? result : compareMaven(a, b);
    }

    // ---------------------------------------------------------------- npm (SemVer 2.0.0)

    private static Integer compareSemver(String a, String b) {
        Matcher ma = SEMVER.matcher(a);
        Matcher mb = SEMVER.matcher(b);
        if (!ma.matches() || !mb.matches()) {
            return null;
        }
        for (int group = 1; group <= 3; group++) {
            int cmp = compareNumeric(orZero(ma.group(group)), orZero(mb.group(group)));
            if (cmp != 0) {
                return cmp;
            }
        }
        String preA = ma.group(4);
        String preB = mb.group(4);
        if (preA == null || preB == null) {
            // A version without a pre-release is newer than the same version with one.
            return preA == null ? (preB == null ? 0 : 1) : -1;
        }
        String[] idsA = preA.split("\\.");
        String[] idsB = preB.split("\\.");
        for (int i = 0; i < Math.min(idsA.length, idsB.length); i++) {
            boolean numA = isDigits(idsA[i]);
            boolean numB = isDigits(idsB[i]);
            int cmp;
            if (numA && numB) {
                cmp = compareNumeric(idsA[i], idsB[i]);
            } else if (numA != numB) {
                cmp = numA ? -1 : 1; // numeric identifiers have lower precedence
            } else {
                cmp = Integer.signum(idsA[i].compareTo(idsB[i]));
            }
            if (cmp != 0) {
                return cmp;
            }
        }
        return Integer.compare(idsA.length, idsB.length);
    }

    // ---------------------------------------------------------------- PyPI (PEP 440)

    private static Integer comparePep440(String a, String b) {
        Pep440 pa = Pep440.parse(a);
        Pep440 pb = Pep440.parse(b);
        if (pa == null || pb == null) {
            return null;
        }
        return pa.compareTo(pb);
    }

    private record Pep440(long epoch, List<String> release, int preRank, String preNumber,
                          String postNumber, String devNumber, String local) implements Comparable<Pep440> {

        /** Rank of a version with no pre-release, so that it sorts after a, b and rc. */
        private static final int FINAL = 3;
        /** Rank of a version like 1.0.dev1, which sorts before 1.0a1. */
        private static final int DEV_ONLY = -1;

        static Pep440 parse(String version) {
            Matcher m = PEP440.matcher(version);
            if (!m.matches()) {
                return null;
            }
            List<String> release = new ArrayList<>(List.of(m.group(2).split("\\.")));
            while (release.size() > 1 && isZero(release.get(release.size() - 1))) {
                release.remove(release.size() - 1);
            }
            String preLetter = m.group(3) == null ? null : m.group(3).toLowerCase(Locale.ROOT);
            String post = m.group(5) != null ? m.group(5) : (m.group(6) != null ? orZero(m.group(7)) : null);
            String dev = m.group(8) != null ? orZero(m.group(9)) : null;
            int preRank;
            if (preLetter != null) {
                preRank = switch (preLetter) {
                    case "a", "alpha" -> 0;
                    case "b", "beta" -> 1;
                    default -> 2; // c, rc, pre, preview
                };
            } else {
                preRank = (post == null && dev != null) ? DEV_ONLY : FINAL;
            }
            return new Pep440(
                    m.group(1) == null ? 0 : Long.parseLong(m.group(1)),
                    release, preRank, orZero(m.group(4)), post, dev,
                    m.group(10) == null ? null : m.group(10).toLowerCase(Locale.ROOT));
        }

        @Override
        public int compareTo(Pep440 other) {
            int cmp = Long.compare(epoch, other.epoch);
            if (cmp != 0) {
                return cmp;
            }
            for (int i = 0; i < Math.max(release.size(), other.release.size()); i++) {
                cmp = compareNumeric(segment(release, i), segment(other.release, i));
                if (cmp != 0) {
                    return cmp;
                }
            }
            cmp = Integer.compare(preRank, other.preRank);
            if (cmp == 0 && preRank != FINAL && preRank != DEV_ONLY) {
                cmp = compareNumeric(preNumber, other.preNumber);
            }
            if (cmp != 0) {
                return cmp;
            }
            cmp = compareOptional(postNumber, other.postNumber, -1);
            if (cmp != 0) {
                return cmp;
            }
            cmp = compareOptional(devNumber, other.devNumber, 1);
            if (cmp != 0) {
                return cmp;
            }
            return compareLocal(local, other.local);
        }

        private static String segment(List<String> release, int index) {
            return index < release.size() ? release.get(index) : "0";
        }

        /** Compares optional numbers; {@code missingSign} says whether a missing value sorts after (1) or before (-1). */
        private static int compareOptional(String a, String b, int missingSign) {
            if (a == null || b == null) {
                return a == null ? (b == null ? 0 : missingSign) : -missingSign;
            }
            return compareNumeric(a, b);
        }

        private static int compareLocal(String a, String b) {
            if (a == null || b == null) {
                return a == null ? (b == null ? 0 : -1) : 1;
            }
            String[] sa = a.split("[-_.]");
            String[] sb = b.split("[-_.]");
            for (int i = 0; i < Math.min(sa.length, sb.length); i++) {
                boolean numA = isDigits(sa[i]);
                boolean numB = isDigits(sb[i]);
                int cmp;
                if (numA && numB) {
                    cmp = compareNumeric(sa[i], sb[i]);
                } else if (numA != numB) {
                    cmp = numA ? 1 : -1; // numeric local segments sort after alphanumeric ones
                } else {
                    cmp = Integer.signum(sa[i].compareTo(sb[i]));
                }
                if (cmp != 0) {
                    return cmp;
                }
            }
            return Integer.compare(sa.length, sb.length);
        }
    }

    // ---------------------------------------------------------------- Maven and fallback

    private static int compareMaven(String a, String b) {
        List<String> ia = mavenItems(a);
        List<String> ib = mavenItems(b);
        for (int i = 0; i < Math.max(ia.size(), ib.size()); i++) {
            String x = i < ia.size() ? ia.get(i) : null;
            String y = i < ib.size() ? ib.get(i) : null;
            int cmp = compareMavenItem(x, y);
            if (cmp != 0) {
                return cmp;
            }
        }
        return 0;
    }

    /** Splits a version into numeric and qualifier items and drops trailing release-equivalent items. */
    private static List<String> mavenItems(String version) {
        List<String> items = new ArrayList<>();
        String lower = version.toLowerCase(Locale.ROOT);
        if (lower.startsWith("v") && lower.length() > 1 && Character.isDigit(lower.charAt(1))) {
            lower = lower.substring(1);
        }
        StringBuilder current = new StringBuilder();
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            boolean separator = c == '.' || c == '-' || c == '_' || c == '+';
            boolean kindChange = current.length() > 0
                    && Character.isDigit(c) != Character.isDigit(current.charAt(current.length() - 1));
            if (separator || kindChange) {
                if (current.length() > 0) {
                    items.add(current.toString());
                    current.setLength(0);
                }
                if (separator) {
                    continue;
                }
            }
            current.append(c);
        }
        if (current.length() > 0) {
            items.add(current.toString());
        }
        while (!items.isEmpty() && compareMavenItem(items.get(items.size() - 1), null) == 0) {
            items.remove(items.size() - 1);
        }
        return items;
    }

    /** Compares two items; {@code null} stands for a missing item (0 or a release). */
    private static int compareMavenItem(String x, String y) {
        if (x == null && y == null) {
            return 0;
        }
        if (x == null) {
            return -compareMavenItem(y, null);
        }
        boolean numX = isDigits(x);
        if (y == null) {
            return numX ? compareNumeric(x, "0") : Integer.compare(qualifierRank(x), MAVEN_RELEASE_RANK);
        }
        boolean numY = isDigits(y);
        if (numX && numY) {
            return compareNumeric(x, y);
        }
        if (numX != numY) {
            return numX ? 1 : -1; // a number is newer than a qualifier: 1.0.1 > 1.0-sp
        }
        int cmp = Integer.compare(qualifierRank(x), qualifierRank(y));
        return cmp != 0 ? cmp : Integer.signum(x.compareTo(y));
    }

    private static int qualifierRank(String qualifier) {
        return MAVEN_QUALIFIERS.getOrDefault(qualifier, MAVEN_UNKNOWN_RANK);
    }

    // ---------------------------------------------------------------- helpers

    /** Compares digit strings of any length without overflow. */
    private static int compareNumeric(String a, String b) {
        String x = stripLeadingZeros(a);
        String y = stripLeadingZeros(b);
        int cmp = Integer.compare(x.length(), y.length());
        return cmp != 0 ? cmp : Integer.signum(x.compareTo(y));
    }

    private static String stripLeadingZeros(String digits) {
        int i = 0;
        while (i < digits.length() - 1 && digits.charAt(i) == '0') {
            i++;
        }
        return digits.substring(i);
    }

    private static boolean isDigits(String s) {
        if (s.isEmpty()) {
            return false;
        }
        for (int i = 0; i < s.length(); i++) {
            if (!Character.isDigit(s.charAt(i))) {
                return false;
            }
        }
        return true;
    }

    private static boolean isZero(String digits) {
        return stripLeadingZeros(digits).equals("0");
    }

    private static String orZero(String digits) {
        return digits == null ? "0" : digits;
    }
}
