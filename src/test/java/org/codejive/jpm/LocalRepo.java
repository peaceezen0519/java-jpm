package org.codejive.jpm;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Map;

/** A Maven repository in a folder, so tests can install artifacts without a network. */
class LocalRepo {
    private final Path dir;

    LocalRepo(Path dir) {
        this.dir = dir;
    }

    /**
     * Adds an artifact in the group "test".
     *
     * @param name the artifact id
     * @param version the version
     * @param dependencies artifacts it depends on, as name:version
     */
    LocalRepo add(String name, String version, String... dependencies) throws IOException {
        Path folder = Files.createDirectories(dir.resolve("test/" + name + "/" + version));
        StringBuilder pom =
                new StringBuilder("<project><modelVersion>4.0.0</modelVersion>")
                        .append(gav(name, version))
                        .append("<dependencies>");
        for (String dependency : dependencies) {
            String[] parts = dependency.split(":");
            pom.append("<dependency>").append(gav(parts[0], parts[1])).append("</dependency>");
        }
        pom.append("</dependencies></project>");
        String file = name + "-" + version;
        write(folder.resolve(file + ".pom"), pom.toString());
        write(folder.resolve(file + ".jar"), "contents of " + file);
        return this;
    }

    private static void write(Path file, String content) throws IOException {
        Files.writeString(file, content);
        try {
            byte[] sha1 = MessageDigest.getInstance("SHA-1").digest(Files.readAllBytes(file));
            Files.writeString(
                    file.resolveSibling(file.getFileName() + ".sha1"),
                    String.format("%040x", new BigInteger(1, sha1)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String gav(String name, String version) {
        return "<groupId>test</groupId><artifactId>"
                + name
                + "</artifactId><version>"
                + version
                + "</version>";
    }

    Map<String, String> asRepositories() {
        return Map.of("local", dir.toUri().toString());
    }
}
