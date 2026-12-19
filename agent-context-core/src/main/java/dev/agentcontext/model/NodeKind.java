package dev.agentcontext.model;

/**
 * Kind of symbol stored in a {@link SymbolNode}.
 * Java types, members, framework artifacts, SQL objects, and config keys each have their own kind.
 */
public enum NodeKind {
    /** A Maven or discovered repository module. */
    MODULE,
    /** A Java package, or a synthetic package used for SQL and config resources. */
    PACKAGE,
    /** A source, class, SQL, or YAML file. */
    FILE,
    /** A Java class, including nested classes. */
    CLASS,
    /** A Java interface. */
    INTERFACE,
    /** A Java record. */
    RECORD,
    /** A Java enum. */
    ENUM,
    /** A Java annotation type. */
    ANNOTATION_TYPE,
    /** A field, enum constant, or record component. */
    FIELD,
    /** A constructor, including a record compact constructor. */
    CONSTRUCTOR,
    /** A method, including a record accessor. */
    METHOD,
    /** An HTTP endpoint inferred from a mapping, Feign method, or HTTP client call. */
    ENDPOINT,
    /** A Feign client declared on an interface. */
    CLIENT,
    /** A Kafka topic consumed or produced by the repository. */
    TOPIC,
    /** A JPA table or a SQL table or view. */
    TABLE,
    /** A SQL or PL/SQL procedure or function. */
    PROCEDURE,
    /** A PL/SQL package or package body. */
    SQL_PACKAGE,
    /** A utPLSQL suite or test. */
    SQL_TEST,
    /** A flattened YAML configuration key. Values are never stored. */
    CONFIG;

    /**
     * Returns whether this kind is a Java type declaration.
     *
     * @return {@code true} for class, interface, record, enum, and annotation type
     */
    public boolean isType() {
        return this == CLASS || this == INTERFACE || this == RECORD || this == ENUM || this == ANNOTATION_TYPE;
    }

    /**
     * Returns whether this kind is a SQL or config resource.
     * SQL tables are excluded; they are identified by a {@code sql-table:} id.
     *
     * @return {@code true} for procedure, SQL package, SQL test, and config
     */
    public boolean isResource() {
        return this == PROCEDURE || this == SQL_PACKAGE || this == SQL_TEST || this == CONFIG;
    }
}
