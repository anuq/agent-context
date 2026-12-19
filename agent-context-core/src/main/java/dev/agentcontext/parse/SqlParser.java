package dev.agentcontext.parse;

import dev.agentcontext.model.NodeKind;
import dev.agentcontext.resolve.Names;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lightweight Oracle SQL and utPLSQL extractor. Procedure bodies are scanned for
 * calls and table names, then discarded. The cache stores signatures only.
 * This is pattern matching, not a SQL parser: CREATE statements, package members,
 * and utPLSQL annotations are recognized by regular expressions.
 */
public final class SqlParser {
    private static final Pattern CREATE = Pattern.compile(
            "(?i)\\bCREATE\\s+(?:OR\\s+REPLACE\\s+)?(?:(?:NON)?EDITIONABLE\\s+)?"
                    + "(PACKAGE\\s+BODY|PACKAGE|PROCEDURE|FUNCTION|TABLE|VIEW)\\s+"
                    + "((?:\"[^\"]+\"|[\\w$#]+)(?:\\.(?:\"[^\"]+\"|[\\w$#]+))?)");
    private static final Pattern PACKAGE_MEMBER = Pattern.compile(
            "(?i)\\b(PROCEDURE|FUNCTION)\\s+((?:\"[^\"]+\"|[\\w$#]+))\\s*(\\(|IS\\b|AS\\b|RETURN\\b)");
    private static final Pattern SUITE = Pattern.compile("(?i)--\\s*%suite\\s*\\((.*)\\)\\s*$");
    private static final Pattern SUITE_PATH = Pattern.compile("(?i)--\\s*%suitepath\\s*\\((.*)\\)\\s*$");
    private static final Pattern TEST = Pattern.compile("(?i)--\\s*%test\\s*\\((.*)\\)\\s*$");
    private static final Pattern CALL = Pattern.compile(
            "(?i)\\b((?:\"[^\"]+\"|[\\w$#]+)(?:\\.(?:\"[^\"]+\"|[\\w$#]+))?)\\s*\\(");
    private static final Pattern TABLE_REF = Pattern.compile(
            "(?i)\\b(?:FROM|JOIN|INTO|UPDATE|TABLE)\\s+((?:\"[^\"]+\"|[\\w$#]+)(?:\\.(?:\"[^\"]+\"|[\\w$#]+))?)");

    public Optional<ParsedFile> parse(Path path, String relativePath, String moduleName, List<String> warnings) {
        String source;
        try {
            source = Files.readString(path, StandardCharsets.UTF_8);
        } catch (IOException exception) {
            warnings.add(relativePath + ": " + exception.getMessage());
            return Optional.empty();
        }
        try {
            return Optional.of(extract(source, relativePath, moduleName));
        } catch (RuntimeException exception) {
            warnings.add(relativePath + ": " + exception.getClass().getSimpleName()
                    + (exception.getMessage() == null ? "" : ": " + exception.getMessage()));
            return Optional.empty();
        }
    }

    private static ParsedFile extract(String source, String relativePath, String moduleName) {
        // Comments are blanked before CREATE matching so a commented-out statement is not indexed.
        // Newlines are kept, so a match offset still maps to the original line number.
        String stripped = stripComments(source);
        List<ParsedFile.Resource> resources = new ArrayList<>();
        Matcher create = CREATE.matcher(stripped);
        List<int[]> spans = new ArrayList<>();
        List<String> kinds = new ArrayList<>();
        List<String> names = new ArrayList<>();
        while (create.find()) {
            spans.add(new int[] {create.start(), create.end()});
            kinds.add(create.group(1).replaceAll("\\s+", " ").toUpperCase(Locale.ROOT));
            names.add(unquote(create.group(2)));
        }
        String currentPackage = null;
        for (int i = 0; i < spans.size(); i++) {
            int start = spans.get(i)[0];
            // Each CREATE owns the text up to the next CREATE. That slice is the body scanned for calls and tables.
            int end = i + 1 < spans.size() ? spans.get(i + 1)[0] : stripped.length();
            String body = stripped.substring(start, end);
            String kind = kinds.get(i);
            String name = names.get(i);
            int line = lineOf(stripped, start);
            if ("PACKAGE".equals(kind) || "PACKAGE BODY".equals(kind)) {
                currentPackage = name;
                resources.add(resource(Names.leaf(name), name, NodeKind.SQL_PACKAGE, "PACKAGE " + name, line, List.of(), List.of(), List.of(), ""));
                // The package spec lists members; the body is where implementations and calls live.
                if ("PACKAGE BODY".equals(kind)) {
                    resources.addAll(packageMembers(body, name, line));
                }
            } else if ("PROCEDURE".equals(kind) || "FUNCTION".equals(kind)) {
                String signature = routineSignature(kind, name, stripped.substring(spans.get(i)[1]));
                resources.add(resource(Names.leaf(name), name, NodeKind.PROCEDURE, signature, line, params(signature), calls(body, name), tables(body), ""));
            } else {
                String label = kind + " " + name;
                resources.add(resource(Names.leaf(name), name, NodeKind.TABLE, label, line, List.of(), List.of(), List.of(name), ""));
            }
        }
        // utPLSQL marks suites and tests with --% annotations, which stripComments would erase.
        resources.addAll(utplsql(source, currentPackage));
        return new ParsedFile(relativePath, moduleName, ParsedFile.FileKind.SQL, "", List.of(), List.of(), dedupe(resources));
    }

    private static List<ParsedFile.Resource> packageMembers(String body, String packageName, int packageLine) {
        List<MemberMatch> matches = new ArrayList<>();
        Matcher matcher = PACKAGE_MEMBER.matcher(body);
        while (matcher.find()) {
            String simple = unquote(matcher.group(2));
            // A package body can repeat the package name. That match is the package itself, not a member.
            if (simple.equalsIgnoreCase(Names.leaf(packageName))) {
                continue;
            }
            matches.add(new MemberMatch(
                    matcher.group(1).toUpperCase(Locale.ROOT),
                    simple,
                    matcher.start(),
                    matcher.start(3)
            ));
        }
        List<ParsedFile.Resource> members = new ArrayList<>();
        for (int i = 0; i < matches.size(); i++) {
            MemberMatch match = matches.get(i);
            // Each member owns the text up to the next member. Scanning the whole package body
            // would attribute a sibling's calls and tables to this procedure.
            int end = i + 1 < matches.size() ? matches.get(i + 1).start : body.length();
            String memberBody = body.substring(match.start, end);
            String qualified = packageName + "." + match.simple;
            String signature = routineSignature(match.kind, qualified, body.substring(match.signatureStart));
            int line = packageLine + lineOf(body, match.start) - 1;
            members.add(resource(
                    match.simple,
                    qualified,
                    NodeKind.PROCEDURE,
                    signature,
                    line,
                    params(signature),
                    calls(memberBody, qualified),
                    tables(memberBody),
                    ""
            ));
        }
        return members;
    }

    private record MemberMatch(String kind, String simple, int start, int signatureStart) {
    }

    private static List<ParsedFile.Resource> utplsql(String source, String packageName) {
        List<ParsedFile.Resource> tests = new ArrayList<>();
        String suite = null;
        String suitePath = null;
        String[] lines = source.split("\\R", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            Matcher suiteMatch = SUITE.matcher(line);
            Matcher pathMatch = SUITE_PATH.matcher(line);
            Matcher testMatch = TEST.matcher(line);
            if (suiteMatch.find()) {
                suite = cleanAnnotation(suiteMatch.group(1));
            } else if (pathMatch.find()) {
                suitePath = cleanAnnotation(pathMatch.group(1));
            } else if (testMatch.find() && suite != null) {
                // A %test outside a %suite has no stable qualified name, so it is ignored.
                String testName = cleanAnnotation(testMatch.group(1));
                String qualified = suite + "." + testName;
                String target = targetOf(suite, suitePath, packageName, source);
                tests.add(resource(testName, qualified, NodeKind.SQL_TEST, "TEST " + qualified, i + 1, List.of(), List.of(), List.of(), target));
            }
        }
        if (suite != null) {
            String target = targetOf(suite, suitePath, packageName, source);
            String signature = "SUITE " + suite + (suitePath == null || suitePath.isBlank() ? "" : " path=" + suitePath);
            tests.add(0, resource(suite, suite, NodeKind.SQL_TEST, signature, 1, suitePath == null ? List.of() : List.of(suitePath), List.of(), List.of(), target));
        }
        return tests;
    }

    private static String targetOf(String suite, String suitePath, String packageName, String source) {
        // Prefer the package declared in the same file. Otherwise use the leaf of %suitepath,
        // and only then fall back to the suite name if the file mentions it.
        if (packageName != null && !packageName.isBlank()) {
            return packageName;
        }
        if (suitePath != null && !suitePath.isBlank()) {
            int slash = Math.max(suitePath.lastIndexOf('/'), suitePath.lastIndexOf('.'));
            String leaf = slash < 0 ? suitePath : suitePath.substring(slash + 1);
            if (!leaf.isBlank()) {
                return leaf;
            }
        }
        String stripped = stripComments(source).toLowerCase(Locale.ROOT);
        if (suite != null && stripped.contains(suite.toLowerCase(Locale.ROOT))) {
            return suite;
        }
        return suite == null ? "" : suite;
    }

    private static ParsedFile.Resource resource(
            String name,
            String qualifiedName,
            NodeKind kind,
            String signature,
            int line,
            List<String> labels,
            List<String> calls,
            List<String> tables,
            String testsTarget
    ) {
        return new ParsedFile.Resource(name, qualifiedName, kind, signature, line, labels, calls, tables, testsTarget);
    }

    private static String routineSignature(String kind, String name, String afterName) {
        String params = parameterList(afterName);
        return kind + " " + name + params;
    }

    private static String parameterList(String text) {
        int start = indexOfParams(text);
        if (start < 0) {
            return "";
        }
        int depth = 0;
        for (int i = start; i < text.length(); i++) {
            char current = text.charAt(i);
            if (current == '(') {
                depth++;
            } else if (current == ')') {
                depth--;
                if (depth == 0) {
                    return text.substring(start, i + 1).replaceAll("\\s+", " ").trim();
                }
            }
        }
        return "";
    }

    private static int indexOfParams(String text) {
        for (int i = 0; i < text.length(); i++) {
            char current = text.charAt(i);
            if (Character.isWhitespace(current)) {
                continue;
            }
            return current == '(' ? i : -1;
        }
        return -1;
    }

    private static List<String> params(String signature) {
        int start = signature.indexOf('(');
        int end = signature.lastIndexOf(')');
        if (start < 0 || end <= start) {
            return List.of();
        }
        String body = signature.substring(start + 1, end).trim();
        if (body.isEmpty()) {
            return List.of();
        }
        List<String> params = new ArrayList<>();
        for (String part : body.split(",")) {
            String trimmed = part.trim();
            if (!trimmed.isEmpty()) {
                params.add(trimmed);
            }
        }
        return params;
    }

    private static List<String> calls(String body, String self) {
        Set<String> names = new LinkedHashSet<>();
        Matcher matcher = CALL.matcher(body);
        while (matcher.find()) {
            String name = unquote(matcher.group(1));
            String simple = Names.leaf(name);
            // Control keywords and common SQL functions also match "name(", so they are not treated as calls.
            if (ignoredCall(simple) || name.equalsIgnoreCase(self) || simple.equalsIgnoreCase(Names.leaf(self))) {
                continue;
            }
            names.add(name);
        }
        return List.copyOf(names);
    }

    private static List<String> tables(String body) {
        Set<String> names = new LinkedHashSet<>();
        Matcher matcher = TABLE_REF.matcher(body);
        while (matcher.find()) {
            names.add(unquote(matcher.group(1)));
        }
        return List.copyOf(names);
    }

    private static boolean ignoredCall(String name) {
        String upper = name.toUpperCase(Locale.ROOT);
        return upper.equals("IF") || upper.equals("ELSIF") || upper.equals("WHILE") || upper.equals("FOR")
                || upper.equals("CASE") || upper.equals("NVL") || upper.equals("COUNT") || upper.equals("SUM")
                || upper.equals("MAX") || upper.equals("MIN") || upper.equals("TO_CHAR") || upper.equals("TO_DATE")
                || upper.equals("TO_NUMBER") || upper.equals("SUBSTR") || upper.equals("TRIM") || upper.equals("UPPER")
                || upper.equals("LOWER") || upper.equals("COALESCE") || upper.equals("EXISTS") || upper.equals("VALUES");
    }

    private static List<ParsedFile.Resource> dedupe(List<ParsedFile.Resource> resources) {
        List<ParsedFile.Resource> unique = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (ParsedFile.Resource resource : resources) {
            String key = resource.kind() + ":" + resource.qualifiedName() + ":" + resource.signature();
            if (seen.add(key)) {
                unique.add(resource);
            }
        }
        return unique;
    }

    private static String stripComments(String source) {
        StringBuilder out = new StringBuilder(source.length());
        int i = 0;
        while (i < source.length()) {
            if (source.startsWith("--", i)) {
                while (i < source.length() && source.charAt(i) != '\n') {
                    out.append(' ');
                    i++;
                }
            } else if (source.startsWith("/*", i)) {
                out.append("  ");
                i += 2;
                while (i < source.length() && !source.startsWith("*/", i)) {
                    out.append(source.charAt(i) == '\n' ? '\n' : ' ');
                    i++;
                }
                if (i < source.length()) {
                    out.append("  ");
                    i += 2;
                }
            } else {
                out.append(source.charAt(i));
                i++;
            }
        }
        return out.toString();
    }

    private static int lineOf(String text, int offset) {
        int line = 1;
        int limit = Math.min(offset, text.length());
        for (int i = 0; i < limit; i++) {
            if (text.charAt(i) == '\n') {
                line++;
            }
        }
        return line;
    }

    private static String unquote(String name) {
        return name == null ? "" : name.replace("\"", "");
    }

    private static String cleanAnnotation(String value) {
        String trimmed = value == null ? "" : value.trim();
        if ((trimmed.startsWith("'") && trimmed.endsWith("'")) || (trimmed.startsWith("\"") && trimmed.endsWith("\""))) {
            trimmed = trimmed.substring(1, trimmed.length() - 1);
        }
        return trimmed.trim();
    }
}
