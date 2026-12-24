package org.codejive.jpm;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

/** Runs jpm as a separate program, the way a user does. */
class JpmProcess {
    final int exitCode;
    final String output;

    private JpmProcess(int exitCode, String output) {
        this.exitCode = exitCode;
        this.output = output;
    }

    /**
     * Runs jpm and waits for it to end.
     *
     * @param dir the folder to run in, which is also used as the home folder
     * @param input the text to send to jpm's standard input
     * @param args the command line arguments
     */
    static JpmProcess run(Path dir, String input, String... args)
            throws IOException, InterruptedException {
        Path java = Paths.get(System.getProperty("java.home"), "bin");
        List<String> options = new ArrayList<>();
        options.add("-Duser.home=" + dir);
        options.add("org.codejive.jpm.Main");
        options.addAll(List.of(args));
        // On Windows ProcessBuilder doesn't keep quotes in arguments, a file does
        Path optionsFile = dir.resolve("options.txt");
        Files.write(
                optionsFile,
                options.stream()
                        .map(o -> '"' + o.replace("\\", "\\\\").replace("\"", "\\\"") + '"')
                        .collect(Collectors.toList()));

        Path in = Files.writeString(dir.resolve("input.txt"), input);
        Path out = dir.resolve("output.txt");
        ProcessBuilder pb = new ProcessBuilder(java.resolve("java").toString(), "@" + optionsFile);
        pb.directory(dir.toFile());
        pb.redirectInput(in.toFile());
        pb.redirectErrorStream(true);
        pb.redirectOutput(out.toFile());
        Map<String, String> env = pb.environment();
        env.put("CLASSPATH", System.getProperty("java.class.path"));
        env.put("PATH", java + File.pathSeparator + env.get("PATH"));

        Process process = pb.start();
        if (!process.waitFor(30, TimeUnit.SECONDS)) {
            process.destroyForcibly().waitFor();
            throw new AssertionError("jpm did not end, output: " + Files.readString(out));
        }
        return new JpmProcess(process.exitValue(), Files.readString(out));
    }
}
