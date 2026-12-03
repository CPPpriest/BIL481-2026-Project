package typosquat;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class DistanceCalculatorTest {

    private final DistanceCalculator calculator = new DistanceCalculator();

    @Test
    void calculateDamerauLevenshtein_countsAdjacentTranspositionAsOneEdit() {
        assertEquals(1, calculator.calculateDamerauLevenshtein("reqeusts", "requests"));
        assertEquals(1, calculator.calculateDamerauLevenshtein("lodahs", "lodash"));
    }

    @Test
    void calculateDamerauLevenshtein_normalizesCaseWhitespaceAndUnderscores() {
        assertEquals(0, calculator.calculateDamerauLevenshtein("  Scikit_Learn ", "scikit-learn"));
    }

    @Test
    void calculateDamerauLevenshtein_handlesEmptyAndNullInputs() {
        assertEquals(3, calculator.calculateDamerauLevenshtein("", "npm"));
        assertEquals(3, calculator.calculateDamerauLevenshtein("npm", ""));
        assertThrows(NullPointerException.class, () -> calculator.calculateDamerauLevenshtein(null, "lodash"));
        assertThrows(NullPointerException.class, () -> calculator.calculateDamerauLevenshtein("lodash", null));
    }

    @Test
    void isPotentialTyposquat_appliesExactMatchBypassAndLengthThresholds() {
        // Tam eşleşmeler false dönmeli (false positive engelleme)
        assertFalse(calculator.isPotentialTyposquat("requests", "requests"));
        assertFalse(calculator.isPotentialTyposquat("my_pkg", "my-pkg"));

        // 4 karakterden kısa isimler: eşik = 1
        assertTrue(calculator.isPotentialTyposquat("wz", "ws"));
        assertFalse(calculator.isPotentialTyposquat("ab", "ws"));

        // 4 ve daha uzun isimler: eşik = 2
        assertTrue(calculator.isPotentialTyposquat("reqeusts", "requests"));
        assertTrue(calculator.isPotentialTyposquat("requeztz", "requests"));
        assertFalse(calculator.isPotentialTyposquat("completely-different", "requests"));
    }
}