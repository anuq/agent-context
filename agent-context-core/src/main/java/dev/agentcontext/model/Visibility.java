package dev.agentcontext.model;

/**
 * Java access level of a type or member.
 * Interface and annotation members that omit a modifier are recorded as {@link #PUBLIC}.
 */
public enum Visibility {
    /** Accessible from any package. */
    PUBLIC,
    /** Accessible from subclasses and the same package. */
    PROTECTED,
    /** Package-private: no access modifier in source. */
    PACKAGE,
    /** Accessible only inside the declaring type. */
    PRIVATE
}
