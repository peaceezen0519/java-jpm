package org.codejive.jpm;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Scripts and build servers look at the exit code to see if a command worked. */
class ExitCodeTest {

    @TempDir Path dir;

    @Test
    void testFailingAction() throws Exception {
        Files.writeString(dir.resolve("app.yml"), "actions:\n  bad: exit 3\n");
        assertThat(JpmProcess.run(dir, "", "do", "bad").exitCode).isEqualTo(3);
    }

    @Test
    void testFailingExec() throws Exception {
        assertThat(JpmProcess.run(dir, "", "exec", "exit 4").exitCode).isEqualTo(4);
    }

    @Test
    void testUnknownAction() throws Exception {
        assertThat(JpmProcess.run(dir, "", "do", "missing").exitCode).isEqualTo(1);
    }

    @Test
    void testUnknownOption() throws Exception {
        assertThat(JpmProcess.run(dir, "", "--no-such-option").exitCode).isEqualTo(2);
    }

    @Test
    void testSuccess() throws Exception {
        JpmProcess jpm = JpmProcess.run(dir, "", "exec", "echo hello");
        assertThat(jpm.exitCode).isZero();
        assertThat(jpm.output).contains("hello");
    }
}
