package com.example.orchestrator.analysis;

import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class DeterministicWorkspaceAnalyzer {

    private static final int MAX_SCANNED_FILES = 20_000;
    private static final int MAX_REPORTED_FILES = 100;
    private static final long MAX_SOURCE_BYTES_FOR_API_SCAN = 1_000_000;
    private static final Set<String> IGNORED_DIRECTORIES = Set.of(
            ".git", ".idea", ".vscode", "build", "dist", "node_modules", "target"
    );
    private static final Set<String> SOURCE_EXTENSIONS = Set.of(
            ".c", ".cs", ".cpp", ".go", ".java", ".js", ".jsx", ".kt", ".py", ".rb", ".rs", ".ts", ".tsx"
    );
    private static final Set<String> BUILD_FILES = Set.of(
            "Cargo.toml", "go.mod", "package.json", "pom.xml", "build.gradle", "build.gradle.kts",
            "settings.gradle", "settings.gradle.kts"
    );
    private static final Pattern API_ANNOTATION = Pattern.compile(
            "@(RequestMapping|GetMapping|PostMapping|PutMapping|PatchMapping|DeleteMapping)\\s*(?:\\(([^)]*)\\))?",
            Pattern.MULTILINE
    );
    private static final Pattern QUOTED_VALUE = Pattern.compile("\"([^\"]*)\"");

    public Map<String, Object> analyze(String workspacePath) throws IOException {
        Path root = Path.of(workspacePath).toAbsolutePath().normalize();
        Map<String, Object> inventory = new LinkedHashMap<>();
        inventory.put("workspaceRoot", root.toString());
        inventory.put("exists", Files.exists(root));

        if (!Files.exists(root)) {
            inventory.put("projectDetected", false);
            inventory.put("workspaceState", "MISSING");
            inventory.put("scannedFileCount", 0);
            inventory.put("truncated", false);
            inventory.put("buildFiles", List.of());
            inventory.put("modules", List.of());
            inventory.put("sourceFiles", List.of());
            inventory.put("testFiles", List.of());
            inventory.put("languageFileCounts", Map.of());
            inventory.put("apiDeclarations", List.of());
            return inventory;
        }
        if (!Files.isDirectory(root)) {
            throw new IOException("Workspace path is not a directory: " + root);
        }

        List<String> buildFiles = new ArrayList<>();
        List<String> sourceFiles = new ArrayList<>();
        List<String> testFiles = new ArrayList<>();
        List<String> modulePaths = new ArrayList<>();
        List<String> apiDeclarations = new ArrayList<>();
        Map<String, Integer> languageFileCounts = new TreeMap<>();
        int[] scannedFileCount = {0};
        boolean[] truncated = {false};

        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) {
                if (!directory.equals(root)
                        && IGNORED_DIRECTORIES.contains(directory.getFileName().toString().toLowerCase(Locale.ROOT))) {
                    return FileVisitResult.SKIP_SUBTREE;
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                if (!attributes.isRegularFile()) {
                    return FileVisitResult.CONTINUE;
                }
                if (scannedFileCount[0] >= MAX_SCANNED_FILES) {
                    truncated[0] = true;
                    return FileVisitResult.TERMINATE;
                }
                scannedFileCount[0]++;

                String relativePath = root.relativize(file).toString().replace('\\', '/');
                String fileName = file.getFileName().toString();
                String lowerName = fileName.toLowerCase(Locale.ROOT);
                String extension = extensionOf(lowerName);

                if (BUILD_FILES.contains(fileName) || lowerName.endsWith(".csproj")) {
                    buildFiles.add(relativePath);
                    if (fileName.equals("pom.xml") || fileName.startsWith("build.gradle")
                            || lowerName.endsWith(".csproj") || fileName.equals("Cargo.toml")
                            || fileName.equals("go.mod")) {
                        Path parent = Path.of(relativePath).getParent();
                        modulePaths.add(parent == null ? "." : parent.toString().replace('\\', '/'));
                    }
                }

                if (SOURCE_EXTENSIONS.contains(extension)) {
                    sourceFiles.add(relativePath);
                    languageFileCounts.merge(extension.substring(1), 1, Integer::sum);
                    if (isTestFile(relativePath, lowerName)) {
                        testFiles.add(relativePath);
                    }
                    if (extension.equals(".java") && attributes.size() <= MAX_SOURCE_BYTES_FOR_API_SCAN) {
                        collectApiDeclarations(file, relativePath, apiDeclarations);
                    }
                }
                return FileVisitResult.CONTINUE;
            }
        });

        Comparator<String> lexical = String::compareTo;
        buildFiles.sort(lexical);
        sourceFiles.sort(lexical);
        testFiles.sort(lexical);
        List<String> modules = modulePaths.stream().distinct().sorted(lexical).toList();
        apiDeclarations.sort(lexical);

        inventory.put("projectDetected", !buildFiles.isEmpty());
        inventory.put("workspaceState", buildFiles.isEmpty() ? "NO_BUILD_MANIFEST_FOUND" : "PROJECT_FOUND");
        inventory.put("scannedFileCount", scannedFileCount[0]);
        inventory.put("truncated", truncated[0]);
        inventory.put("ignoredDirectoryNames", IGNORED_DIRECTORIES.stream().sorted().toList());
        inventory.put("buildFiles", limited(buildFiles));
        inventory.put("modules", limited(modules));
        inventory.put("sourceFiles", limited(sourceFiles));
        inventory.put("testFiles", limited(testFiles));
        inventory.put("languageFileCounts", languageFileCounts);
        inventory.put("apiDeclarations", limited(apiDeclarations));
        return inventory;
    }

    private static String extensionOf(String fileName) {
        int dot = fileName.lastIndexOf('.');
        return dot < 0 ? "" : fileName.substring(dot);
    }

    private static boolean isTestFile(String relativePath, String lowerName) {
        String path = "/" + relativePath.toLowerCase(Locale.ROOT) + "/";
        return path.contains("/test/") || path.contains("/tests/")
                || lowerName.endsWith("test.java") || lowerName.endsWith("tests.java")
                || lowerName.endsWith(".test.js") || lowerName.endsWith(".test.ts")
                || lowerName.endsWith(".spec.js") || lowerName.endsWith(".spec.ts");
    }

    private static void collectApiDeclarations(Path file, String relativePath, List<String> declarations)
            throws IOException {
        String source = Files.readString(file);
        Matcher annotations = API_ANNOTATION.matcher(source);
        while (annotations.find()) {
            String route = "";
            Matcher value = QUOTED_VALUE.matcher(annotations.group(2) == null ? "" : annotations.group(2));
            if (value.find()) {
                route = value.group(1);
            }
            declarations.add(relativePath + ": @" + annotations.group(1) + (route.isEmpty() ? "" : " " + route));
        }
    }

    private static List<String> limited(List<String> values) {
        return values.size() <= MAX_REPORTED_FILES
                ? List.copyOf(values)
                : List.copyOf(values.subList(0, MAX_REPORTED_FILES));
    }
}
