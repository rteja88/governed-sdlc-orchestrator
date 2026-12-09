package com.example.orchestrator;

import com.example.orchestrator.analysis.DeterministicWorkspaceAnalyzer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeterministicWorkspaceAnalyzerTest {

    @TempDir
    Path tempDir;

    private final DeterministicWorkspaceAnalyzer analyzer = new DeterministicWorkspaceAnalyzer();

    @Test
    void inventoriesBuildFilesSourcesTestsAndApiMappingsDeterministically() throws Exception {
        Files.createDirectories(tempDir.resolve("src/main/java/example"));
        Files.createDirectories(tempDir.resolve("src/test/java/example"));
        Files.createDirectories(tempDir.resolve("target/generated"));
        Files.writeString(tempDir.resolve("pom.xml"), "<project/>");
        Files.writeString(tempDir.resolve("src/main/java/example/LinksController.java"),
                "class LinksController { @GetMapping(\"/links\") void links() {} }");
        Files.writeString(tempDir.resolve("src/test/java/example/LinksControllerTest.java"), "class LinksControllerTest {}");
        Files.writeString(tempDir.resolve("target/generated/Ignored.java"), "class Ignored {}");

        Map<String, Object> result = analyzer.analyze(tempDir.toString());

        assertEquals("PROJECT_FOUND", result.get("workspaceState"));
        assertEquals(List.of("pom.xml"), result.get("buildFiles"));
        assertEquals(List.of("src/main/java/example/LinksController.java",
                "src/test/java/example/LinksControllerTest.java"), result.get("sourceFiles"));
        assertEquals(List.of("src/test/java/example/LinksControllerTest.java"), result.get("testFiles"));
        assertEquals(List.of("src/main/java/example/LinksController.java: @GetMapping /links"),
                result.get("apiDeclarations"));
        assertEquals(Map.of("java", 2), result.get("languageFileCounts"));
    }

    @Test
    void distinguishesMissingWorkspaceFromAWorkspaceWithoutBuildManifest() throws Exception {
        Map<String, Object> missing = analyzer.analyze(tempDir.resolve("missing").toString());
        assertEquals("MISSING", missing.get("workspaceState"));
        assertFalse((Boolean) missing.get("projectDetected"));

        Files.writeString(tempDir.resolve("notes.txt"), "not a project");
        Map<String, Object> unrecognized = analyzer.analyze(tempDir.toString());
        assertEquals("NO_BUILD_MANIFEST_FOUND", unrecognized.get("workspaceState"));
        assertTrue((Boolean) unrecognized.get("exists"));
        assertFalse((Boolean) unrecognized.get("projectDetected"));
    }

    @Test
    void rejectsAFileWhereAWorkspaceDirectoryIsExpected() throws Exception {
        Path file = tempDir.resolve("not-a-directory");
        Files.writeString(file, "content");

        assertThrows(IOException.class, () -> analyzer.analyze(file.toString()));
    }
}
