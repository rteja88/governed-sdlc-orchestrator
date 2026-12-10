package com.example.orchestrator.service;

import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Locale;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

@Component
public class ProjectArtifactPackager {

    private static final Set<String> IGNORED_DIRECTORIES = Set.of(".git", "target", "node_modules", "build", "dist");
    private static final Set<String> EXCLUDED_FILES = Set.of(
            ".env", ".netrc", ".npmrc", ".pypirc", "credentials", "id_rsa", "id_ed25519"
    );

    public Path createZip(Path workspace, Path archivePath) throws IOException {
        Path root = workspace.toAbsolutePath().normalize();
        Path archive = archivePath.toAbsolutePath().normalize();
        if (!Files.isDirectory(root) || archive.startsWith(root)) {
            throw new IOException("Project archive paths are invalid.");
        }
        Files.createDirectories(archive.getParent());
        try (OutputStream output = Files.newOutputStream(archive);
             ZipOutputStream zip = new ZipOutputStream(output)) {
            Files.walkFileTree(root, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) {
                    if (!directory.equals(root)
                            && IGNORED_DIRECTORIES.contains(directory.getFileName().toString())) {
                        return FileVisitResult.SKIP_SUBTREE;
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                    if (!attributes.isRegularFile() || isSensitiveFile(file)) {
                        return FileVisitResult.CONTINUE;
                    }
                    String entryName = root.relativize(file).toString().replace('\\', '/');
                    zip.putNextEntry(new ZipEntry(entryName));
                    Files.copy(file, zip);
                    zip.closeEntry();
                    return FileVisitResult.CONTINUE;
                }
            });
        }
        return archive;
    }

    private static boolean isSensitiveFile(Path file) {
        String fileName = file.getFileName().toString().toLowerCase(Locale.ROOT);
        return EXCLUDED_FILES.contains(fileName)
                || (fileName.startsWith(".env.") && !fileName.equals(".env.example"))
                || fileName.endsWith(".pem")
                || fileName.endsWith(".key")
                || fileName.endsWith(".p12")
                || fileName.endsWith(".pfx")
                || fileName.endsWith(".keystore");
    }
}
