package br.com.agenteslocal.files;

import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.layout.Pane;
import javafx.scene.paint.Color;
import javafx.scene.shape.SVGPath;
import javafx.scene.transform.Affine;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** SVG file and folder icons bundled with the desktop app. */
public final class FileKindIcon {
    private static final Map<String, String> FOLDERS = Map.ofEntries(
            Map.entry("src", "src"), Map.entry("app", "app"),
            Map.entry("components", "components"), Map.entry("hooks", "hook"),
            Map.entry("guards", "guard"), Map.entry("interceptors", "interceptor"),
            Map.entry("api", "api"), Map.entry("docs", "docs"),
            Map.entry("documentation", "docs"), Map.entry("features", "features"),
            Map.entry("shared", "shared"), Map.entry("test", "test"),
            Map.entry("tests", "test"), Map.entry("tools", "tools"),
            Map.entry("utils", "utils"), Map.entry("public", "public"),
            Map.entry("config", "config"), Map.entry("configuration", "config"),
            Map.entry(".git", "git"), Map.entry(".github", "github"),
            Map.entry("java", "java"), Map.entry("typescript", "typescript"),
            Map.entry("angular", "angular"), Map.entry("react", "react-components"),
            Map.entry("interfaces", "interface"), Map.entry("pipes", "pipe"),
            Map.entry("db", "database"), Map.entry("database", "database"),
            Map.entry("layout", "layout"), Map.entry("flow-builder", "flow"));
    private static final Map<String, Glyph> CACHE = new ConcurrentHashMap<>();

    private FileKindIcon() { }

    public static Node forPath(Path path, boolean directory, boolean expanded) {
        String name = path.getFileName() == null ? "" : path.getFileName().toString().toLowerCase(Locale.ROOT);
        String iconName = directory ? folderIcon(name, expanded) : fileIcon(name);
        return draw(CACHE.computeIfAbsent(iconName, FileKindIcon::load));
    }

    private static String folderIcon(String name, boolean expanded) {
        String type = FOLDERS.get(name);
        if (type == null) return expanded ? "folder-open" : "folder";
        return "folder-" + type + (expanded ? "-open" : "");
    }

    private static String fileIcon(String name) {
        if (name.startsWith("dockerfile") || name.startsWith("docker-compose")) return "docker";
        if (name.equals("package.json") || name.equals("package-lock.json")) return "npm";
        if (name.equals(".gitignore") || name.equals(".gitattributes")) return "git";
        if (name.startsWith(".env") || name.endsWith(".properties")) return "settings";
        if (name.endsWith(".component.ts")) return "angular-component.clone";
        if (name.endsWith(".directive.ts")) return "angular-directive.clone";
        if (name.endsWith(".service.ts")) return "angular-service.clone";
        if (name.endsWith(".guard.ts")) return "angular-guard.clone";
        if (name.endsWith(".interceptor.ts")) return "angular-interceptor.clone";
        if (name.endsWith(".pipe.ts")) return "angular-pipe.clone";
        if (name.equals("angular.json")) return "angular";
        if (name.endsWith(".tsx")) return "react_ts";
        if (name.endsWith(".jsx")) return "react";
        if (name.endsWith(".d.ts")) return "typescript-def";
        if (name.endsWith(".ts")) return "typescript";
        if (name.endsWith(".js") || name.endsWith(".mjs") || name.endsWith(".cjs")) return "javascript";
        if (name.endsWith(".java")) return "java";
        if (name.endsWith(".py")) return "python";
        if (name.endsWith(".html")) return "html";
        if (name.endsWith(".css") || name.endsWith(".scss") || name.endsWith(".sass")) return "css";
        if (name.endsWith(".vue")) return "vue";
        if (name.endsWith(".go")) return "go";
        if (name.endsWith(".rs")) return "rust";
        if (name.endsWith(".kt") || name.endsWith(".kts")) return "kotlin";
        if (name.endsWith(".php")) return "php";
        if (name.endsWith(".sql") || name.endsWith(".db")) return "database";
        if (name.endsWith(".json")) return "json";
        if (name.endsWith(".md")) return "markdown";
        if (name.endsWith(".svg")) return "svg";
        if (name.endsWith(".yml") || name.endsWith(".yaml")) return "yaml";
        if (name.endsWith(".xml")) return "xml";
        if (name.endsWith(".pdf")) return "pdf";
        if (name.endsWith(".png") || name.endsWith(".jpg") || name.endsWith(".jpeg")
                || name.endsWith(".webp") || name.endsWith(".gif")) return "image";
        return "file";
    }

    private static Glyph load(String name) {
        try (InputStream resource = FileKindIcon.class.getResourceAsStream("/file-icons/" + name + ".svg")) {
            if (resource == null) return name.equals("file") ? emptyGlyph() : load("file");
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            Element root = factory.newDocumentBuilder().parse(resource).getDocumentElement();
            String[] box = root.getAttribute("viewBox").trim().split("[ ,]+", 4);
            double minX = Double.parseDouble(box[0]);
            double minY = Double.parseDouble(box[1]);
            double width = Double.parseDouble(box[2]);
            double height = Double.parseDouble(box[3]);
            List<Layer> layers = new ArrayList<>();
            NodeList paths = root.getElementsByTagName("path");
            for (int i = 0; i < paths.getLength(); i++) {
                Element path = (Element) paths.item(i);
                String data = path.getAttribute("d");
                if (data.isBlank()) continue;
                Color fill = color(attribute(path, "fill", "#c6c6c6"));
                Color stroke = color(attribute(path, "stroke", "none"));
                double strokeWidth = number(attribute(path, "stroke-width", "1"), 1);
                double opacity = number(attribute(path, "opacity", "1"), 1);
                layers.add(new Layer(data, fill, stroke, strokeWidth, opacity));
            }
            return new Glyph(minX, minY, width, height, List.copyOf(layers));
        } catch (Exception error) {
            return emptyGlyph();
        }
    }

    private static String attribute(Element element, String name, String fallback) {
        org.w3c.dom.Node current = element;
        while (current instanceof Element ancestor) {
            String value = ancestor.getAttribute(name);
            if (!value.isBlank()) return value;
            current = ancestor.getParentNode();
        }
        return fallback;
    }

    private static Color color(String value) {
        if (value.equals("none")) return null;
        if (value.startsWith("url(")) return Color.web("#a084dd");
        try { return Color.web(value); }
        catch (IllegalArgumentException ignored) { return Color.web("#c6c6c6"); }
    }

    private static double number(String value, double fallback) {
        try { return Double.parseDouble(value); }
        catch (NumberFormatException ignored) { return fallback; }
    }

    private static Glyph emptyGlyph() {
        return new Glyph(0, 0, 16, 16,
                List.of(new Layer("M3 1h7l3 3v11H3z", Color.web("#7d8790"), null, 1, 1)));
    }

    private static Node draw(Glyph glyph) {
        Pane icon = new Pane();
        icon.setMinSize(18, 18);
        icon.setPrefSize(18, 18);
        icon.setMaxSize(18, 18);
        Group artwork = new Group();
        for (Layer layer : glyph.layers()) {
            SVGPath path = new SVGPath();
            path.setContent(layer.data());
            path.setFill(layer.fill());
            path.setStroke(layer.stroke());
            path.setStrokeWidth(layer.strokeWidth());
            path.setOpacity(layer.opacity());
            artwork.getChildren().add(path);
        }
        double scale = 17.0 / Math.max(glyph.width(), glyph.height());
        double x = (18 - glyph.width() * scale) / 2 - glyph.minX() * scale;
        double y = (18 - glyph.height() * scale) / 2 - glyph.minY() * scale;
        artwork.getTransforms().add(new Affine(scale, 0, x, 0, scale, y));
        icon.getChildren().add(artwork);
        return icon;
    }

    private record Layer(String data, Color fill, Color stroke, double strokeWidth, double opacity) { }
    private record Glyph(double minX, double minY, double width, double height, List<Layer> layers) { }
}
