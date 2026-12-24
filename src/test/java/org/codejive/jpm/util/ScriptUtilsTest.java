package org.codejive.jpm.util;

import static org.assertj.core.api.Assertions.*;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Tests for ScriptUtils class, focusing on command processing and variable substitution. */
class ScriptUtilsTest {

    @Test
    void testProcessCommandWithDepsSubstitution() throws Exception {
        List<Path> classpath =
                Arrays.asList(
                        Paths.get("deps/lib1.jar"),
                        Paths.get("deps/lib2.jar"),
                        Paths.get("deps/lib3.jar"));

        String command = "java -cp {{deps}} MainClass";
        String result = ScriptUtils.processCommand(command, classpath, null);

        // Use the actual paths from the classpath as they would be processed
        String expectedClasspath =
                String.join(
                        File.pathSeparator,
                        classpath.get(0).toString(),
                        classpath.get(1).toString(),
                        classpath.get(2).toString());
        assertThat(result).isEqualTo("java -cp " + expectedClasspath + " MainClass");
    }

    @Test
    void testProcessCommandWithoutDepsSubstitution() throws Exception {
        List<Path> classpath = Arrays.asList(Paths.get("deps/lib1.jar"));
        String command = "echo Hello World";
        String result = ScriptUtils.processCommand(command, classpath, null);
        // Command should remain unchanged since no {{deps}} variable
        assertThat(result).isEqualTo("echo Hello World");
    }

    @Test
    void testProcessCommandWithEmptyClasspath() throws Exception {
        List<Path> classpath = Collections.emptyList();
        String command = "java -cp \"{{deps}}\" MainClass";
        String result = ScriptUtils.processCommand(command, classpath, null);
        // {{deps}} should be replaced with empty string
        assertThat(result).isEqualTo("java -cp \"\" MainClass");
    }

    @Test
    void testProcessCommandWithNullClasspath() throws Exception {
        String command = "java -cp \"{{deps}}\" MainClass";
        String result = ScriptUtils.processCommand(command, null, null);
        // {{deps}} should be replaced with empty string
        assertThat(result).isEqualTo("java -cp \"\" MainClass");
    }

    @Test
    void testProcessCommandWithPathTokens() throws Exception {
        String command = "java -cp .{/}libs{:}.{/}ext{:}{~}{/}usrlibs MainClass";
        String result = ScriptUtils.processCommand(command, null, null);
        String expectedPath =
                ScriptUtils.isWindows()
                        ? ".\\libs;.\\ext;" + System.getProperty("user.home") + "\\usrlibs"
                        : "./libs:./ext:~/usrlibs";
        assertThat(result).isEqualTo("java -cp " + expectedPath + " MainClass");
    }

    @Test
    void testProcessCommandWithPathReplacement() throws Exception {
        String command = "java -cp {./libs:./ext:~/usrlibs} MainClass";
        String result = ScriptUtils.processCommand(command, null, null);
        String expectedPath =
                ScriptUtils.isWindows()
                        ? ".\\libs;.\\ext;" + System.getProperty("user.home") + "\\usrlibs"
                        : "./libs:./ext:~/usrlibs";
        assertThat(result).isEqualTo("java -cp " + expectedPath + " MainClass");
    }

    @Test
    void testProcessCommandWithPathReplacement2() throws Exception {
        String command = "java -cp {~/usrlibs:./libs:./ext} MainClass";
        String result = ScriptUtils.processCommand(command, null, null);
        String expectedPath =
                ScriptUtils.isWindows()
                        ? System.getProperty("user.home") + "\\usrlibs;.\\libs;.\\ext"
                        : "~/usrlibs:./libs:./ext";
        assertThat(result).isEqualTo("java -cp " + expectedPath + " MainClass");
    }

    @Test
    void testProcessCommandWithMultipleDepsReferences() throws Exception {
        List<Path> classpath = Arrays.asList(Paths.get("deps/lib1.jar"));
        String command = "java -cp {{deps}} MainClass && java -cp {{deps}} TestClass";
        String result = ScriptUtils.processCommand(command, classpath, null);

        // Use the actual path as it would be processed
        String expectedPath = classpath.get(0).toString();
        assertThat(result)
                .isEqualTo(
                        "java -cp "
                                + expectedPath
                                + " MainClass && java -cp "
                                + expectedPath
                                + " TestClass");
    }

    @Test
    void testIsWindows() {
        boolean result = ScriptUtils.isWindows();
        // The result should match the current OS
        String os = System.getProperty("os.name").toLowerCase();
        assertThat(result).isEqualTo(os.contains("win"));
    }

    @Test
    void testProcessCommandMultipleSubs() throws Exception {
        // Integration test combining variable substitution and path handling
        List<Path> classpath =
                Arrays.asList(Paths.get("deps/lib1.jar"), Paths.get("deps/lib2.jar"));

        String command = "java -cp .{:}.{/}libs{/}*{:}{{deps}} -Dmyprop=value MainClass arg1";
        String result = ScriptUtils.processCommand(command, classpath, null);

        // Use the actual paths as they would be processed
        String expectedClasspath =
                String.join(
                        File.pathSeparator,
                        classpath.get(0).toString(),
                        classpath.get(1).toString());
        if (ScriptUtils.isWindows()) {
            expectedClasspath = ".;.\\libs\\*;" + expectedClasspath;
        } else {
            expectedClasspath = ".:./libs/*:" + expectedClasspath;
        }
        assertThat(result)
                .isEqualTo("java -cp " + expectedClasspath + " -Dmyprop=value MainClass arg1");
    }

    @Test
    void testProcessCommandArgsFilesSkip() throws Exception {
        List<Path> classpath =
                Arrays.asList(Paths.get("deps/lib1.jar"), Paths.get("deps/lib2.jar"));

        String command = "java -cp @[.{:}.{/}libs{/}*{:}{{deps}}] -Dmyprop=value MainClass arg1";
        String result = ScriptUtils.processCommand(command, classpath, null);

        // Use the actual paths as they would be processed
        String expectedClasspath =
                String.join(
                        File.pathSeparator,
                        classpath.get(0).toString(),
                        classpath.get(1).toString());
        if (ScriptUtils.isWindows()) {
            expectedClasspath = ".;.\\libs\\*;" + expectedClasspath;
        } else {
            expectedClasspath = ".:./libs/*:" + expectedClasspath;
        }
        assertThat(result)
                .isEqualTo("java -cp " + expectedClasspath + " -Dmyprop=value MainClass arg1");
    }

    @Test
    void testProcessCommandArgsFilesUse() throws Exception {
        List<Path> classpath =
                Arrays.asList(Paths.get("deps/lib1.jar"), Paths.get("deps/lib2.jar"));

        try (ScriptUtils.ArgsFiles argsFiles = new ScriptUtils.ArgsFiles()) {
            String command =
                    "java -cp @[.{:}.{/}libs{/}*{:}{{deps}}] -Dmyprop=value MainClass arg1";
            String result = ScriptUtils.processCommand(command, classpath, argsFiles::create);

            assertThat(argsFiles.files).hasSize(1);
            assertThat(argsFiles.files.get(0)).exists();

            String expectedArgsFile = argsFiles.files.get(0).toString();
            assertThat(result)
                    .isEqualTo("java -cp @" + expectedArgsFile + " -Dmyprop=value MainClass arg1");

            String expectedContents =
                    String.join(
                            File.pathSeparator,
                            ".",
                            Paths.get("./libs/STAR").toString().replace("STAR", "*"),
                            classpath.get(0).toString(),
                            classpath.get(1).toString());
            assertThat(argsFiles.files.get(0)).hasContent(expectedContents);
        }
    }

    @Test
    void testProcessCommandArgsFilesUse2() throws Exception {
        List<Path> classpath =
                Arrays.asList(Paths.get("deps/lib1.jar"), Paths.get("deps/lib2.jar"));

        try (ScriptUtils.ArgsFiles argsFiles = new ScriptUtils.ArgsFiles()) {
            String command =
                    "java @[-cp .{:}.{/}libs{/}*{:}{{deps}} -Dmyprop=value MainClass arg1]";
            String result = ScriptUtils.processCommand(command, classpath, argsFiles::create);

            assertThat(argsFiles.files).hasSize(1);
            assertThat(argsFiles.files.get(0)).exists();

            String expectedArgsFile = argsFiles.files.get(0).toString();
            assertThat(result).isEqualTo("java @" + expectedArgsFile);

            String expectedContents =
                    "-cp "
                            + String.join(
                                    File.pathSeparator,
                                    ".",
                                    Paths.get("./libs/STAR").toString().replace("STAR", "*"),
                                    classpath.get(0).toString(),
                                    classpath.get(1).toString())
                            + " -Dmyprop=value MainClass arg1";
            assertThat(argsFiles.files.get(0)).hasContent(expectedContents);
        }
    }

    @Test
    void testProcessMultiCommandArgsFilesUse() throws Exception {
        List<Path> classpath =
                Arrays.asList(Paths.get("deps/lib1.jar"), Paths.get("deps/lib2.jar"));

        try (ScriptUtils.ArgsFiles argsFiles = new ScriptUtils.ArgsFiles()) {
            String command =
                    "javac -cp @[.{/}libs{/}*{:}{{deps}}] -d classes --source-path src {src/MainClass.java} && java -cp @[classes{:}.{/}libs{/}*{:}{{deps}}] -Dmyprop=value MainClass arg1";
            String result = ScriptUtils.processCommand(command, classpath, argsFiles::create);

            assertThat(argsFiles.files).hasSize(2);
            assertThat(argsFiles.files.get(0)).exists();
            assertThat(argsFiles.files.get(1)).exists();

            String expectedArgsFile1 = argsFiles.files.get(0).toString();
            String expectedArgsFile2 = argsFiles.files.get(1).toString();
            assertThat(result)
                    .isEqualTo(
                            "javac -cp @"
                                    + expectedArgsFile1
                                    + " -d classes --source-path src {src/MainClass.java} && java -cp @"
                                    + expectedArgsFile2
                                    + " -Dmyprop=value MainClass arg1");

            String expectedContents1 =
                    String.join(
                            File.pathSeparator,
                            Paths.get("./libs/STAR").toString().replace("STAR", "*"),
                            classpath.get(0).toString(),
                            classpath.get(1).toString());
            assertThat(argsFiles.files.get(0)).hasContent(expectedContents1);
            String expectedContents2 = "classes" + File.pathSeparator + expectedContents1;
            assertThat(argsFiles.files.get(1)).hasContent(expectedContents2);
        }
    }

    @Test
    void testProcessCommandWithInvalidClasspath() {
        String command = "./mvnw spotless:apply package -DskipTests";
        String result = ScriptUtils.suggestSubstitutions(command);
        // Substitutions should not have treated spottless:apply as a classpath
        assertThat(result).isEqualTo("{./mvnw} spotless:apply package -DskipTests");
    }

    @Test
    void testQuoteArgumentForSh() {
        assertThat(ScriptUtils.quoteArgument("--name=a/b.txt", false)).isEqualTo("--name=a/b.txt");
        assertThat(ScriptUtils.quoteArgument("a b", false)).isEqualTo("'a b'");
        assertThat(ScriptUtils.quoteArgument("it's", false)).isEqualTo("'it'\\''s'");
        assertThat(ScriptUtils.quoteArgument("", false)).isEqualTo("''");
    }

    @Test
    void testQuoteArgumentForCmd() {
        assertThat(ScriptUtils.quoteArgument("--name=a\\b.txt", true)).isEqualTo("--name=a\\b.txt");
        assertThat(ScriptUtils.quoteArgument("a & b", true)).isEqualTo("\"a & b\"");
        assertThat(ScriptUtils.quoteArgument("my dir\\", true)).isEqualTo("\"my dir\\\\\"");
        assertThat(ScriptUtils.quoteArgument("100%", true)).isEqualTo("^\"100^%^\"");
        assertThat(ScriptUtils.quoteArgument("a\"b", true)).isEqualTo("^\"a\\^\"b^\"");
        assertThat(ScriptUtils.quoteArgument("", true)).isEqualTo("\"\"");
    }

    @Test
    void testCommandWord() {
        assertThat(ScriptUtils.commandWord("&&")).isEqualTo("&&");
        assertThat(ScriptUtils.commandWord("@[-cp {{deps}}]")).isEqualTo("@[-cp {{deps}}]");
        assertThat(ScriptUtils.commandWord("a b")).isEqualTo(ScriptUtils.literalArgument("a b"));
    }

    @Test
    void testClosingBracketInArgsFile() {
        List<String> contents = new ArrayList<>();
        String result =
                ScriptUtils.processCommand(
                        "java @[-Dx=a[1{]} Main] b{]}",
                        Collections.emptyList(),
                        content -> {
                            contents.add(content);
                            return Paths.get("args.txt");
                        });
        assertThat(result).isEqualTo("java @args.txt b]");
        assertThat(contents).containsExactly("-Dx=a[1] Main");
    }

    @Test
    void testClosingBracketWithoutArgsFile() {
        String result =
                ScriptUtils.processCommand(
                        "java @[-Dx=a[1{]} Main]", Collections.emptyList(), null);
        assertThat(result).isEqualTo("java -Dx=a[1] Main");
    }

    @Test
    void testOutputIsShownBeforeTheLineEnds() throws Exception {
        PipedInputStream in = new PipedInputStream();
        PipedOutputStream program = new PipedOutputStream(in);
        ByteArrayOutputStream shown = new ByteArrayOutputStream();
        Thread copier =
                new Thread(
                        () -> {
                            try {
                                ScriptUtils.copyOutput(in, new PrintStream(shown));
                            } catch (IOException e) {
                                throw new UncheckedIOException(e);
                            }
                        });
        copier.start();
        try {
            program.write("Name? ".getBytes());
            program.flush();
            long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (shown.size() == 0 && System.nanoTime() < end) {
                Thread.sleep(20);
            }
            assertThat(shown.toString()).isEqualTo("Name? ");
        } finally {
            program.close();
            copier.join();
        }
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "curl https://example.com/x",
                "curl \"https://example.com/x?a=1&b=2\"",
                "java Main --url=https://example.com/x",
                "java Main jdbc:h2:tcp://localhost/db",
                "java Main file:///tmp/x"
            })
    void testWebAddressesAreNotPaths(String command) {
        assertThat(ScriptUtils.suggestSubstitutions(command)).isEqualTo(command);
    }

    @Test
    void testPathsNextToAWebAddressAreStillConverted() {
        assertThat(ScriptUtils.suggestSubstitutions("curl https://example.com/x -o lib/x.jar"))
                .isEqualTo("curl https://example.com/x -o {./lib/x.jar}");
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "java Main --out=target/x",
                "java -Dtype=application/json Main",
                "java Main \"--out=my dir/x\"",
                "gcc -Ilib/include main.c",
                "MODE=a/b env"
            })
    void testOptionsAreNotPaths(String command) {
        assertThat(ScriptUtils.suggestSubstitutions(command)).isEqualTo(command);
    }

    @Test
    void testPathsNextToAnOptionAreStillConverted() {
        assertThat(ScriptUtils.suggestSubstitutions("javac --release=11 -d out/classes src/A.java"))
                .isEqualTo("javac --release=11 -d {./out/classes} {./src/A.java}");
    }

    @Test
    void testClassPathInAnOptionIsConverted() {
        String command =
                ScriptUtils.suggestSubstitutions("java --class-path={{deps}}:lib/x.jar Main");
        String result =
                ScriptUtils.processCommand(command, List.of(Paths.get("deps", "a.jar")), null);
        String classpath =
                String.join(
                        File.pathSeparator,
                        Paths.get(".", "deps", "a.jar").toString(),
                        Paths.get("lib", "x.jar").toString());
        assertThat(result).isEqualTo("java --class-path=" + classpath + " Main");
    }
}
