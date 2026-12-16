package com.example.orchestrator.governance;

import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.Set;

@Component
public class WorkspaceGovernanceManager {

    private static final int MAX_COPY_FILES = 20_000;
    private static final long MAX_COPY_BYTES = 200L * 1024 * 1024;
    private static final Set<String> IGNORED_COPY_DIRECTORIES = Set.of(
            ".git", ".idea", ".vscode", "build", "dist", "node_modules", "target"
    );
    private static final Set<String> EXCLUDED_COPY_FILES = Set.of(
            ".env", ".netrc", ".npmrc", ".pypirc", "credentials", "id_rsa", "id_ed25519"
    );

    public Path resolveWithinRoot(String allowedRoot, String requestedPath) {
        Path root = Paths.get(allowedRoot).toAbsolutePath().normalize();
        Path resolved = Paths.get(requestedPath).toAbsolutePath().normalize();
        if (!resolved.startsWith(root)) {
            throw new SecurityException("Workspace path is outside the configured root: " + requestedPath);
        }
        try {
            if (Files.exists(root) && Files.exists(resolved)
                    && !resolved.toRealPath().startsWith(root.toRealPath())) {
                throw new SecurityException("Workspace symlink resolves outside the configured root: " + requestedPath);
            }
        } catch (IOException ex) {
            throw new IllegalArgumentException("Could not verify workspace path: " + requestedPath, ex);
        }
        return resolved;
    }

    public Path resolveSafePath(String repoPath, String relativeFile) throws IOException {
        Path root = Paths.get(repoPath).toAbsolutePath().normalize();
        Path resolved = root.resolve(relativeFile).normalize();
        if (!resolved.startsWith(root)) {
            throw new SecurityException("Path traversal blocked outside workspace: " + relativeFile);
        }
        Files.createDirectories(resolved.getParent());
        return resolved;
    }

    public Path createIsolatedWorkspace(Path sourcePath, Path destinationPath) throws IOException {
        Path destination = destinationPath.toAbsolutePath().normalize();
        Path source = sourcePath == null ? null : sourcePath.toAbsolutePath().normalize();
        if (source != null && (source.equals(destination)
                || destination.startsWith(source)
                || source.startsWith(destination))) {
            throw new SecurityException("Source and generated workspaces must be separate paths.");
        }
        if (Files.exists(destination)) {
            throw new IOException("The isolated workspace already exists: " + destination);
        }
        Files.createDirectories(destination);
        if (source == null) {
            return destination;
        }
        if (Files.isSymbolicLink(source) || !Files.isDirectory(source)) {
            throw new IOException("The brownfield source must be an existing, non-symlink directory: " + source);
        }

        int[] copiedFiles = {0};
        long[] copiedBytes = {0};
        Files.walkFileTree(source, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) {
                if (!directory.equals(source)
                        && IGNORED_COPY_DIRECTORIES.contains(directory.getFileName().toString().toLowerCase(Locale.ROOT))) {
                    return FileVisitResult.SKIP_SUBTREE;
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                if (attributes.isSymbolicLink()) {
                    throw new SecurityException("Symbolic links are not allowed in brownfield input: " + file);
                }
                if (!attributes.isRegularFile() || isSensitiveFile(file)) {
                    return FileVisitResult.CONTINUE;
                }
                copiedFiles[0]++;
                copiedBytes[0] += attributes.size();
                if (copiedFiles[0] > MAX_COPY_FILES || copiedBytes[0] > MAX_COPY_BYTES) {
                    throw new IOException("Brownfield source exceeds the isolated-copy size limit.");
                }
                Path target = destination.resolve(source.relativize(file)).normalize();
                if (!target.startsWith(destination)) {
                    throw new SecurityException("Brownfield file resolved outside the isolated workspace.");
                }
                Files.createDirectories(target.getParent());
                Files.copy(file, target, StandardCopyOption.COPY_ATTRIBUTES);
                return FileVisitResult.CONTINUE;
            }
        });
        return destination;
    }

    private static boolean isSensitiveFile(Path file) {
        String fileName = file.getFileName().toString().toLowerCase(Locale.ROOT);
        return EXCLUDED_COPY_FILES.contains(fileName)
                || fileName.startsWith(".env.")
                || fileName.endsWith(".pem")
                || fileName.endsWith(".key")
                || fileName.endsWith(".p12")
                || fileName.endsWith(".pfx")
                || fileName.endsWith(".keystore");
    }

    public String createSnapshot(String snapshotRoot, String runId, String repoPath) throws IOException {
        Path src = Paths.get(repoPath).toAbsolutePath().normalize();
        Files.createDirectories(src);
        Path snapDir = Paths.get(snapshotRoot, runId).toAbsolutePath().normalize();
        deleteRecursively(snapDir);
        copyRecursively(src, snapDir);
        return snapDir.toString();
    }

    public void restoreSnapshot(String snapshotPath, String repoPath) throws IOException {
        if (snapshotPath == null) return;
        Path backup = Paths.get(snapshotPath).toAbsolutePath().normalize();
        Path target = Paths.get(repoPath).toAbsolutePath().normalize();
        if (Files.exists(backup)) {
            deleteRecursively(target);
            copyRecursively(backup, target);
        }
    }

    public static String sha256Short(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 6; i++) {
                sb.append(String.format("%02x", digest[i]));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable.", e);
        }
    }

    private void copyRecursively(Path source, Path dest) throws IOException {
        Files.walkFileTree(source, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path directory, BasicFileAttributes attributes) throws IOException {
                Files.createDirectories(dest.resolve(source.relativize(directory)));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                Path target = dest.resolve(source.relativize(file));
                Files.createDirectories(target.getParent());
                Files.copy(file, target, StandardCopyOption.REPLACE_EXISTING);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private void deleteRecursively(Path root) throws IOException {
        if (!Files.exists(root)) return;
        Files.walkFileTree(root, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attributes) throws IOException {
                Files.delete(file);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult postVisitDirectory(Path directory, IOException exception) throws IOException {
                if (exception != null) {
                    throw exception;
                }
                Files.delete(directory);
                return FileVisitResult.CONTINUE;
            }
        });
    }
}
