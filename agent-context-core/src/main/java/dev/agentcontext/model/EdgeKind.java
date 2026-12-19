package dev.agentcontext.model;

/**
 * Directed relationship between two {@link SymbolNode} ids.
 * Each constant documents the meaning of {@code from -> to}.
 */
public enum EdgeKind {
    /** Parent contains a child: module to package, package to type, type to member, or outer type to nested type. */
    CONTAINS,
    /** A type or resource is declared in a source or class file: symbol to {@code file:} node. */
    DECLARED_IN,
    /** A class or record extends a superclass: subtype to supertype. */
    EXTENDS,
    /** A type implements an interface: implementing type to interface. */
    IMPLEMENTS,
    /** A method overrides a parent method: overriding method to overridden method. */
    OVERRIDES,
    /** A method, constructor, or SQL procedure calls another member: caller to callee. */
    CALLS,
    /** A field, method, or constructor references a type: member to used type. */
    USES_TYPE,
    /** A source file imports a type: {@code file:} node to imported type. */
    IMPORTS,
    /** A type or member carries an annotation: annotated symbol to annotation type. */
    ANNOTATED_WITH,
    /** One module depends on another: depending module to dependency module. */
    DEPENDS_ON,
    /** A controller, handler, or Feign client publishes an HTTP endpoint or client: owner to endpoint or client. */
    EXPOSES,
    /** A method calls a remote HTTP endpoint: caller method to endpoint. */
    INVOKES,
    /** A listener method receives messages from a topic: consumer method to topic. */
    CONSUMES,
    /** A method sends messages to a topic: producer method to topic. */
    PRODUCES,
    /** A type, repository, or SQL procedure reads or writes persistent data: owner to table or entity. */
    PERSISTS,
    /** A Spring bean depends on another bean: wiring type to injected type. */
    WIRES,
    /** A utPLSQL suite or test covers a SQL package or procedure: test to target. */
    TESTS,
    /** A type or member binds a configuration key: Java symbol to config key. */
    CONFIGURES
}
