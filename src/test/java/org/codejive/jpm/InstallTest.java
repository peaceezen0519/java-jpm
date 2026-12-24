package org.codejive.jpm;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.codejive.jpm.config.AppInfo;
import org.codejive.jpm.util.SyncResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Tests for installing artifacts, using a repository in a temporary folder. */
class InstallTest {
    @TempDir Path dir;

    private String originalDir;
    private LocalRepo repo;

    @BeforeEach
    void setUp() {
        originalDir = System.getProperty("user.dir");
        System.setProperty("user.dir", dir.toString());
        repo = new LocalRepo(dir.resolve("repo"));
    }

    @AfterEach
    void tearDown() {
        System.setProperty("user.dir", originalDir);
    }

    private SyncResult install(Path appFile, String... artifacts) throws Exception {
        return Jpm.builder()
                .directory(dir.resolve("deps"))
                .cacheDir(dir.resolve("cache"))
                .appFile(appFile)
                .build()
                .install(artifacts, repo.asRepositories());
    }

    private String[] dependencies(Path appFile) throws IOException {
        return AppInfo.read(appFile).getDependencyGAVs();
    }

    @Test
    void testInstallWritesToTheGivenAppFile() throws Exception {
        repo.add("one", "1.0").add("two", "1.0");
        Path app = dir.resolve("app.yml");
        Path other = dir.resolve("other.yml");
        Files.writeString(app, "dependencies:\n- test:one:1.0\n");
        Files.writeString(other, "name: other\n");

        install(other, "test:two:1.0");

        assertThat(dependencies(other)).containsExactly("test:two:1.0");
        assertThat(AppInfo.read(other).name()).isEqualTo("other");
        assertThat(Files.readString(app)).isEqualTo("dependencies:\n- test:one:1.0\n");
    }

    @Test
    void testInstallCreatesTheGivenAppFile() throws Exception {
        repo.add("one", "1.0");
        Path other = dir.resolve("other.yml");

        install(other, "test:one:1.0");

        assertThat(dependencies(other)).containsExactly("test:one:1.0");
        assertThat(dir.resolve("app.yml")).doesNotExist();
    }

    @Test
    void testInstallWritesToAppYmlByDefault() throws Exception {
        repo.add("one", "1.0");

        install(null, "test:one:1.0");

        assertThat(dependencies(dir.resolve("app.yml"))).containsExactly("test:one:1.0");
    }

    private List<String> installedFiles() throws IOException {
        try (Stream<Path> files = Files.list(dir.resolve("deps"))) {
            return files.map(f -> f.getFileName().toString()).sorted().collect(Collectors.toList());
        }
    }

    @Test
    void testAnotherVersionReplacesTheOldOne() throws Exception {
        repo.add("lib", "1.0", "old-helper:1.0", "shared:1.0")
                .add("lib", "2.0", "new-helper:1.0", "shared:1.0")
                .add("old-helper", "1.0")
                .add("new-helper", "1.0")
                .add("shared", "1.0")
                .add("other", "1.0", "shared:1.0");
        Path app = dir.resolve("app.yml");
        install(app, "test:lib:1.0", "test:other:1.0");
        Files.writeString(dir.resolve("deps/mine.jar"), "added by hand");

        SyncResult stats = install(app, "test:lib:2.0");

        assertThat(dependencies(app)).containsExactly("test:lib:2.0", "test:other:1.0");
        assertThat(installedFiles())
                .containsExactly(
                        "lib-2.0.jar",
                        "mine.jar",
                        "new-helper-1.0.jar",
                        "other-1.0.jar",
                        "shared-1.0.jar");
        assertThat(stats.copied).isEqualTo(2);
        assertThat(stats.deleted).isEqualTo(2);
    }

    @Test
    void testReplacingCanBringBackAVersionForAnotherArtifact() throws Exception {
        repo.add("lib", "1.0", "shared:1.0")
                .add("lib", "2.0")
                .add("shared", "1.0")
                .add("shared", "2.0")
                .add("other", "1.0", "shared:2.0");
        Path app = dir.resolve("app.yml");
        install(app, "test:lib:1.0", "test:other:1.0");
        assertThat(installedFiles()).contains("shared-1.0.jar").doesNotContain("shared-2.0.jar");

        install(app, "test:lib:2.0");

        assertThat(installedFiles())
                .containsExactly("lib-2.0.jar", "other-1.0.jar", "shared-2.0.jar");
    }

    @Test
    void testDuplicatesFromOlderVersionsOfJpmAreCleanedUp() throws Exception {
        repo.add("lib", "1.0").add("lib", "2.0").add("lib", "3.0");
        Path app = dir.resolve("app.yml");
        Files.writeString(app, "dependencies:\n- test:lib:1.0\n- test:lib:2.0\n");
        Path deps = Files.createDirectories(dir.resolve("deps"));
        Files.writeString(deps.resolve("lib-1.0.jar"), "contents of lib-1.0");
        Files.writeString(deps.resolve("lib-2.0.jar"), "contents of lib-2.0");

        install(app, "test:lib:3.0");

        assertThat(dependencies(app)).containsExactly("test:lib:3.0");
        assertThat(installedFiles()).containsExactly("lib-3.0.jar");
    }

    @Test
    void testInstallingTheSameVersionAgainChangesNothing() throws Exception {
        repo.add("lib", "1.0");
        Path app = dir.resolve("app.yml");
        install(app, "test:lib:1.0");

        SyncResult stats = install(app, "test:lib:1.0");

        assertThat(dependencies(app)).containsExactly("test:lib:1.0");
        assertThat(installedFiles()).containsExactly("lib-1.0.jar");
        assertThat(stats.deleted).isZero();
    }

    @Test
    void testAFileThatIsNotTheOldArtifactIsKept() throws Exception {
        repo.add("lib", "1.0").add("lib", "2.0");
        Path app = dir.resolve("app.yml");
        Files.writeString(app, "dependencies:\n- test:lib:1.0\n");
        Path deps = Files.createDirectories(dir.resolve("deps"));
        Files.writeString(deps.resolve("lib-1.0.jar"), "a version I changed myself");

        install(app, "test:lib:2.0");

        assertThat(installedFiles()).containsExactly("lib-1.0.jar", "lib-2.0.jar");
    }

    @Test
    void testAnOldVersionThatIsGoneDoesNotStopTheNewOne() throws Exception {
        repo.add("lib", "2.0");
        Path app = dir.resolve("app.yml");
        Files.writeString(app, "dependencies:\n- test:lib:1.0\n");

        install(app, "test:lib:2.0");

        assertThat(dependencies(app)).containsExactly("test:lib:2.0");
        assertThat(installedFiles()).containsExactly("lib-2.0.jar");
    }

    @Test
    void testOtherExtensionsAndClassifiersAreOtherArtifacts() {
        List<String> dependencies =
                new ArrayList<>(List.of("g:a:1", "g:a:jar:sources:1", "g:a:zip:1", "g:b:1"));

        List<String> replaced =
                Jpm.addDependencies(dependencies, new String[] {"g:a:jar:2", "g:a:zip:3"});

        assertThat(dependencies)
                .containsExactly("g:a:jar:2", "g:a:jar:sources:1", "g:a:zip:3", "g:b:1");
        assertThat(replaced).containsExactly("g:a:1", "g:a:zip:1");
    }
}
