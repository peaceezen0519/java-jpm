package org.codejive.jpm;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Arguments have to reach the program that is started the way the user gave them. */
class ArgumentsTest {
    private static final String PRINT_ARGS = "org.codejive.jpm.PrintArgs";

    @TempDir Path dir;

    @BeforeEach
    void setUp() throws Exception {
        Files.writeString(
                dir.resolve("app.yml"),
                "actions:\n  run: java "
                        + PRINT_ARGS
                        + "\n  show: java "
                        + PRINT_ARGS
                        + " first\n");
    }

    private static List<String> received(JpmProcess jpm) {
        assertThat(jpm.exitCode).as(jpm.output).isZero();
        return jpm.output
                .lines()
                .filter(l -> l.startsWith("["))
                .map(l -> l.substring(1, l.length() - 1))
                .collect(Collectors.toList());
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "plain",
                "two  words",
                "a&b|c<d>e",
                "a; exit 5",
                "it's",
                "say \"hi there\" & go",
                "$HOME `id` $(id)",
                "%PATH% 100%",
                "*.txt",
                "(x)",
                "a^b!",
                "back\\slash\\",
                "ends with \\",
                "src/main/x",
                "https://example.com/a?b=c&d=e",
                "{/}{:}{./x}",
                "@[x]",
                ""
            })
    void testArgumentsStayTheSame(String arg) throws Exception {
        assertThat(received(JpmProcess.run(dir, "", "do", "run", "-a", arg, "-a", "last")))
                .containsExactly(arg, "last");
    }

    @Test
    void testArgumentsOfSeveralActions() throws Exception {
        assertThat(received(JpmProcess.run(dir, "", "do", "run", "-a", "a b", "show", "--arg=c d")))
                .containsExactly("a b", "first", "c d");
    }

    @Test
    void testArgumentsOfAlias() throws Exception {
        assertThat(received(JpmProcess.run(dir, "", "run", "--name", "a b", "c&d")))
                .containsExactly("--name", "a b", "c&d");
    }

    @Test
    void testExecKeepsWordsTogether() throws Exception {
        assertThat(
                        received(
                                JpmProcess.run(
                                        dir, "", "exec", "java", PRINT_ARGS, "a  b", "it's", "")))
                .containsExactly("a  b", "it's", "");
    }

    @Test
    void testExecStillReplacesTokens() throws Exception {
        String sep = System.getProperty("path.separator");
        assertThat(received(JpmProcess.run(dir, "", "exec", "java", PRINT_ARGS, "a{:}b", "c d")))
                .containsExactly("a" + sep + "b", "c d");
    }

    @Test
    void testExecStillTakesACompleteCommand() throws Exception {
        String command = "java " + PRINT_ARGS + " \"a b\" && java " + PRINT_ARGS + " c";
        assertThat(received(JpmProcess.run(dir, "", "exec", command))).containsExactly("a b", "c");
    }

    @Test
    void testExecStillTakesOperatorsAsWords() throws Exception {
        assertThat(
                        received(
                                JpmProcess.run(
                                        dir,
                                        "",
                                        "exec",
                                        "java",
                                        PRINT_ARGS,
                                        "a",
                                        "&&",
                                        "java",
                                        PRINT_ARGS,
                                        "b")))
                .containsExactly("a", "b");
    }
}
