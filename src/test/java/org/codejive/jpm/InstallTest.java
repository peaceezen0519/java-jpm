package org.codejive.jpm;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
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
}
