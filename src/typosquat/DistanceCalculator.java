package typosquat;

import java.util.Locale;
import java.util.Objects;

 /*
 * Computes string similarity metrics for detecting potential typosquatting
 * attacks in npm and PyPI dependencies using Damerau-Levenshtein distance (FR-5.1).
 */
public class DistanceCalculator {

    public int calculateDamerauLevenshtein(String source, String target) {
        Objects.requireNonNull(source, "Source package name must not be null");
        Objects.requireNonNull(target, "Target package name must not be null");

        String s1 = normalize(source);
        String s2 = normalize(target);

        return calculateWithin(s1, s2, Math.max(s1.length(), s2.length()));
    }

    /**
     * Computes the distance for normalized names, returning limit + 1 when it exceeds limit.
     * A distance within the limit stays close to the diagonal of the edit matrix.
     */
    int calculateWithin(String source, String target, int limit) {
        int sourceLength = source.length();
        int targetLength = target.length();
        int beyondLimit = limit + 1;
        if (Math.abs(sourceLength - targetLength) > limit) {
            return beyondLimit;
        }

        int[] twoRowsBack = new int[targetLength + 1];
        int[] previous = new int[targetLength + 1];
        int[] current = new int[targetLength + 1];
        for (int j = 0; j <= Math.min(targetLength, beyondLimit); j++) {
            previous[j] = j;
        }

        for (int i = 1; i <= sourceLength; i++) {
            int first = Math.max(1, i - limit);
            int last = Math.min(targetLength, i + limit);
            current[first - 1] = first == 1 && i <= limit ? i : beyondLimit;
            if (last < targetLength) {
                current[last + 1] = beyondLimit;
            }
            for (int j = first; j <= last; j++) {
                int cost = source.charAt(i - 1) == target.charAt(j - 1) ? 0 : 1;
                int distance = Math.min(previous[j] + 1, current[j - 1] + 1);
                distance = Math.min(distance, previous[j - 1] + cost);
                if (i > 1 && j > 1
                        && source.charAt(i - 1) == target.charAt(j - 2)
                        && source.charAt(i - 2) == target.charAt(j - 1)) {
                    distance = Math.min(distance, twoRowsBack[j - 2] + cost);
                }
                current[j] = distance;
            }
            int[] reusable = twoRowsBack;
            twoRowsBack = previous;
            previous = current;
            current = reusable;
        }
        return Math.min(previous[targetLength], beyondLimit);
    }

    /**
     * Evaluates typosquatting risk per FR-5.1 using a limit of 1 for targets shorter than
     * 4 characters and a limit of 2 for other targets.
     */
    public boolean isPotentialTyposquat(String candidate, String popular) {
        String normCandidate = normalize(candidate);
        String normPopular = normalize(popular);

        if (normCandidate.equals(normPopular)) {
            return false;
        }

        int distance = calculateDamerauLevenshtein(normCandidate, normPopular);
        int threshold = normPopular.length() < 4 ? 1 : 2;

        return distance <= threshold;
    }

    private String normalize(String input) {
        return input.trim().toLowerCase(Locale.ROOT).replace('_', '-');
    }
}
