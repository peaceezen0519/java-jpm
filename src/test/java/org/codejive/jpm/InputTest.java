package org.codejive.jpm;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Programs started by an action have to be able to read what the user types. */
class InputTest {
    @TempDir Path dir;

    @BeforeEach
    void setUp() throws Exception {
        Files.writeString(
                dir.resolve("app.yml"), "actions:\n  run: java org.codejive.jpm.AskName\n");
    }

    @Test
    void testActionReadsInput() throws Exception {
        JpmProcess jpm = JpmProcess.run(dir, "Ann\n", "do", "run");
        assertThat(jpm.output).contains("Name? Hello Ann");
        assertThat(jpm.exitCode).isZero();
    }

    @Test
    void testActionSeesTheEndOfTheInput() throws Exception {
        assertThat(JpmProcess.run(dir, "", "do", "run").output).contains("Name? no input");
    }
}
