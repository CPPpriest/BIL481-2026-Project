package core;

import org.apache.maven.artifact.versioning.ComparableVersion;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Orders versions for dependency diffs, registry validation, and fixed-version selection.
 * Parses npm SemVer and PyPI PEP 440. Maven ordering also handles unknown ecosystems
 * and pairs of versions outside their ecosystem's syntax.
 */
public final class VersionOrder {

    private static final String SEMVER_SUFFIX = "(?:-([0-9A-Za-z-]+(?:\\.[0-9A-Za-z-]+)*))?"
            + "(?:\\+[0-9A-Za-z-]+(?:\\.[0-9A-Za-z-]+)*)?$";
    private static final Pattern NPM_LOCK_VERSION = Pattern.compile(
            "^[vV]?\\d+\\.\\d+\\.\\d+" + SEMVER_SUFFIX);
    private static final Pattern SEMVER = Pattern.compile(
            "^[vV=]?\\s*(\\d+)(?:\\.(\\d+))?(?:\\.(\\d+))?" + SEMVER_SUFFIX);

    private static final Pattern PEP440 = Pattern.compile(
            "^v?(?:(\\d+)!)?(\\d+(?:\\.\\d+)*)"
                    + "(?:[-_.]?(a|b|c|rc|alpha|beta|pre|preview)[-_.]?(\\d+)?)?"
                    + "(?:-(\\d+)|[-_.]?(post|rev|r)[-_.]?(\\d+)?)?"
                    + "(?:[-_.]?(dev)[-_.]?(\\d+)?)?"
                    + "(?:\\+([a-z0-9]+(?:[-_.][a-z0-9]+)*))?$",
            Pattern.CASE_INSENSITIVE);

    private VersionOrder() {
    }

    public static boolean isPythonVersion(String version) {
        return version != null && PEP440.matcher(version).matches();
    }

    public static boolean isNpmVersion(String version) {
        return version != null && NPM_LOCK_VERSION.matcher(version).matches();
    }

    /** Returns a negative number for an older left version, zero for equal precedence, or a positive number. */
    public static int compare(String ecosystem, String v1, String v2) {
        String a = v1.trim();
        String b = v2.trim();
        if (a.equals(b)) {
            return 0;
        }
        String eco = ecosystem == null ? "" : ecosystem.toLowerCase(Locale.ROOT);
        return switch (eco) {
            case "npm" -> compareSemver(a, b);
            case "pypi", "python" -> comparePep440(a, b);
            default -> compareMaven(a, b);
        };
    }

    // ---------------------------------------------------------------- npm (SemVer 2.0.0)

    private static int compareSemver(String a, String b) {
        Matcher ma = SEMVER.matcher(a);
        Matcher mb = SEMVER.matcher(b);
        boolean validA = ma.matches();
        boolean validB = mb.matches();
        if (!validA || !validB) {
            return compareFallback(a, b, validA, validB);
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

    private static int comparePep440(String a, String b) {
        Pep440 pa = Pep440.parse(a);
        Pep440 pb = Pep440.parse(b);
        if (pa == null || pb == null) {
            return compareFallback(a, b, pa != null, pb != null);
        }
        return pa.compareTo(pb);
    }

    private record Pep440(String epoch, List<String> release, int preRank, String preNumber,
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
            List<String> release = List.of(m.group(2).split("\\."));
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
                    orZero(m.group(1)),
                    release, preRank, orZero(m.group(4)), post, dev,
                    m.group(10) == null ? null : m.group(10).toLowerCase(Locale.ROOT));
        }

        @Override
        public int compareTo(Pep440 other) {
            int cmp = compareNumeric(epoch, other.epoch);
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

    private static int compareMaven(String a, String b) {
        return new ComparableVersion(a).compareTo(new ComparableVersion(b));
    }

    /** Keep invalid versions below valid versions so mixed inputs still have a total order. */
    private static int compareFallback(String a, String b, boolean validA, boolean validB) {
        return validA != validB ? Boolean.compare(validA, validB) : compareMaven(a, b);
    }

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

    private static String orZero(String digits) {
        return digits == null ? "0" : digits;
    }
}
