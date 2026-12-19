package dev.agentcontext.build;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Finds Maven modules by reading {@code pom.xml} module lists and standard source roots.
 * Property interpolation is limited to {@code project.groupId}, {@code project.artifactId},
 * and {@code project.version}. Profiles are not expanded.
 */
public final class RepoDiscoverer {
    private RepoDiscoverer() {
    }

    public static List<ModuleSpec> discover(Path repositoryRoot, boolean includeTests) {
        return discover(repositoryRoot, includeTests, new ArrayList<>());
    }

    public static List<ModuleSpec> discover(Path repositoryRoot, boolean includeTests, List<String> warnings) {
        Path root = repositoryRoot.toAbsolutePath().normalize();
        List<ModuleSpec> modules = new ArrayList<>();
        discover(root, root, includeTests, modules, warnings == null ? new ArrayList<>() : warnings);
        modules.sort((left, right) -> left.name().compareTo(right.name()));
        return List.copyOf(modules);
    }

    private static void discover(
            Path repositoryRoot,
            Path directory,
            boolean includeTests,
            List<ModuleSpec> sink,
            List<String> warnings
    ) {
        Path pom = directory.resolve("pom.xml");
        Pom pomInfo = Files.isRegularFile(pom) ? readPom(pom, warnings) : null;
        // An aggregator POM only lists children. Indexing it would add an empty parent module.
        if (pomInfo != null && !pomInfo.modules.isEmpty() && "pom".equals(pomInfo.packaging)) {
            for (String module : pomInfo.modules) {
                discover(repositoryRoot, directory.resolve(module).normalize(), includeTests, sink, warnings);
            }
            return;
        }
        List<Path> sources = new ArrayList<>();
        addIfDirectory(sources, directory.resolve("src/main/java"));
        addIfDirectory(sources, directory.resolve("target/generated-sources/annotations"));
        if (includeTests) {
            addIfDirectory(sources, directory.resolve("src/test/java"));
        }
        List<Path> classes = new ArrayList<>();
        addIfDirectory(classes, directory.resolve("target/classes"));
        if (includeTests) {
            addIfDirectory(classes, directory.resolve("target/test-classes"));
        }
        // Database and config modules often have no Java sources. Keep them when SQL or YAML is present.
        boolean resources = dev.agentcontext.parse.ResourceScanner.hasIndexableResources(directory, includeTests);
        if (sources.isEmpty() && classes.isEmpty() && !resources) {
            return;
        }
        String name = pomInfo != null && pomInfo.artifactId != null ? pomInfo.artifactId : directory.getFileName().toString();
        List<String> dependencies = pomInfo == null ? List.of() : List.copyOf(pomInfo.dependencies);
        sink.add(new ModuleSpec(name, directory, sources, classes, dependencies));
    }

    private static void addIfDirectory(List<Path> paths, Path path) {
        if (Files.isDirectory(path)) {
            paths.add(path);
        }
    }

    private static Pom readPom(Path pom, List<String> warnings) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            // A POM is untrusted input during discovery. Rejecting DTDs blocks external entity expansion.
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            Document document = factory.newDocumentBuilder().parse(pom.toFile());
            Element root = document.getDocumentElement();
            Pom info = new Pom();
            String parentGroup = text(child(root, "parent"), "groupId");
            String parentVersion = text(child(root, "parent"), "version");
            info.groupId = firstNonBlank(text(root, "groupId"), parentGroup);
            info.artifactId = text(root, "artifactId");
            info.version = firstNonBlank(text(root, "version"), parentVersion);
            info.packaging = firstNonBlank(text(root, "packaging"), "jar");
            Element modules = child(root, "modules");
            if (modules != null) {
                for (Element module : children(modules, "module")) {
                    String path = module.getTextContent() == null ? "" : module.getTextContent().trim();
                    if (!path.isBlank()) {
                        info.modules.add(path);
                    }
                }
            }
            Element dependencies = child(root, "dependencies");
            if (dependencies != null) {
                for (Element dependency : children(dependencies, "dependency")) {
                    String group = interpolate(text(dependency, "groupId"), info);
                    String artifact = interpolate(text(dependency, "artifactId"), info);
                    if (group != null && artifact != null) {
                        info.dependencies.add(group + ":" + artifact);
                    }
                }
            }
            info.dependencies.sort(String::compareTo);
            return info;
        } catch (IOException | RuntimeException | org.xml.sax.SAXException | javax.xml.parsers.ParserConfigurationException exception) {
            // One unreadable POM should not stop the rest of the repository from being indexed.
            warnings.add("Unable to read POM " + pom + ": " + exception.getMessage());
            return null;
        }
    }

    private static String interpolate(String value, Pom pom) {
        if (value == null) {
            return null;
        }
        return value
                .replace("${project.groupId}", pom.groupId == null ? "" : pom.groupId)
                .replace("${project.artifactId}", pom.artifactId == null ? "" : pom.artifactId)
                .replace("${project.version}", pom.version == null ? "" : pom.version);
    }

    private static String firstNonBlank(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }

    private static String text(Element parent, String name) {
        if (parent == null) {
            return null;
        }
        Element child = child(parent, name);
        if (child == null || child.getTextContent() == null) {
            return null;
        }
        String text = child.getTextContent().trim();
        return text.isEmpty() ? null : text;
    }

    private static Element child(Element parent, String localName) {
        if (parent == null) {
            return null;
        }
        List<Element> found = children(parent, localName);
        return found.isEmpty() ? null : found.get(0);
    }

    private static List<Element> children(Element parent, String localName) {
        List<Element> found = new ArrayList<>();
        NodeList nodes = parent.getChildNodes();
        for (int i = 0; i < nodes.getLength(); i++) {
            Node node = nodes.item(i);
            if (node instanceof Element element && localName.equals(localName(element))) {
                found.add(element);
            }
        }
        return found;
    }

    private static String localName(Element element) {
        return element.getLocalName() != null ? element.getLocalName() : element.getNodeName();
    }

    private static final class Pom {
        private String groupId;
        private String artifactId;
        private String version;
        private String packaging = "jar";
        private final List<String> modules = new ArrayList<>();
        private final List<String> dependencies = new ArrayList<>();
    }
}
