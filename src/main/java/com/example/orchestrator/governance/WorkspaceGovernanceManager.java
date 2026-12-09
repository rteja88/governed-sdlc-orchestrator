package com.example.orchestrator.governance;

import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.Comparator;

@Component
public class WorkspaceGovernanceManager {

    public Path resolveSafePath(String repoPath, String relativeFile) throws IOException {
        Path root = Paths.get(repoPath).toAbsolutePath().normalize();
        Path resolved = root.resolve(relativeFile).normalize();
        if (!resolved.startsWith(root)) {
            throw new SecurityException("Path traversal blocked outside workspace: " + relativeFile);
        }
        Files.createDirectories(resolved.getParent());
        return resolved;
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
        } catch (Exception e) {
            return Integer.toHexString(input.hashCode());
        }
    }

    private void copyRecursively(Path source, Path dest) throws IOException {
        Files.walk(source).forEach(path -> {
            try {
                Path target = dest.resolve(source.relativize(path));
                if (Files.isDirectory(path)) {
                    Files.createDirectories(target);
                } else {
                    Files.createDirectories(target.getParent());
                    Files.copy(path, target, StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        });
    }

    private void deleteRecursively(Path root) throws IOException {
        if (!Files.exists(root)) return;
        Files.walk(root)
                .sorted(Comparator.reverseOrder())
                .forEach(path -> {
                    try {
                        Files.deleteIfExists(path);
                    } catch (IOException ignored) {
                    }
                });
    }
}
