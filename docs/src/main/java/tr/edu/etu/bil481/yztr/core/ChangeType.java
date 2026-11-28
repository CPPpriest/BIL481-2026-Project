package tr.edu.etu.bil481.yztr.core;

/**
 * Classifies how a dependency changed between base and head Git refs (FR-2.1).
 */
public enum ChangeType {
    ADDED,
    REMOVED,
    UPGRADED,
    DOWNGRADED,
    UNCHANGED
}