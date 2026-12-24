package org.codejive.jpm.util;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Utility class for executing scripts with path conversion and variable substitution. */
public class ScriptUtils {
    // Marks text that has to stay the way it is while the rest of the command is processed
    private static final String LITERAL_START = "\u0001";
    private static final String LITERAL_END = "\u0002";
    private static final Pattern LITERAL =
            Pattern.compile(LITERAL_START + "([\\w-]*)" + LITERAL_END);

    private static final Pattern SAFE_FOR_SH = Pattern.compile("[\\w@%+=:,./-]+");
    private static final Pattern SAFE_FOR_CMD = Pattern.compile("[\\w@+=:,./\\\\-]+");
    // Options like --out=lib/x and variables like MODE=a/b, possibly with quotes around them
    private static final Pattern OPTION = Pattern.compile("^[\"']?(-|[\\w.-]+=)");
    private static final Pattern NEEDS_QUOTES = Pattern.compile("[\\s\"']");
    private static final Pattern TOKEN =
            Pattern.compile("\\{\\{deps}}|\\{[/:;~\\]]}|\\{[.~]/[^}]*}|@\\[");

    /**
     * Executes a script command with variable substitution and path conversion.
     *
     * @param command The command to execute
     * @param classpath The classpath to use for {{deps}} substitution
     * @param verbose If true, prints the command before execution
     * @return The exit code of the executed command
     * @throws IOException if an error occurred during execution
     * @throws InterruptedException if the execution was interrupted
     */
    public static int executeScript(String command, List<Path> classpath, boolean verbose)
            throws IOException, InterruptedException {
        // We do a first pass of processing just to know the size of the command
        String tmpCommand = processCommand(command, classpath, null);
        boolean useArgsFiles =
                (isWindows() && tmpCommand.length() > 8000)
                        || (!isWindows() && tmpCommand.length() > 32000);

        command = suggestSubstitutions(command);

        try (ArgsFiles argsFiles = new ArgsFiles()) {
            // Process the command for variable substitution and path conversion
            String processedCommand =
                    processCommand(command, classpath, useArgsFiles ? argsFiles::create : null);
            if (verbose) {
                System.out.println("> " + processedCommand);
            }

            // Prepare the command for execution using a shell or cmd
            String[] commandTokens =
                    isWindows()
                            ? new String[] {"cmd.exe", "/s", "/c", quoteForCmd(processedCommand)}
                            : new String[] {"/bin/sh", "-c", processedCommand};

            ProcessBuilder pb = new ProcessBuilder(commandTokens);
            pb.redirectErrorStream(true);
            // Let the command read what the user types
            pb.redirectInput(ProcessBuilder.Redirect.INHERIT);
            Process p = pb.start();
            copyOutput(p.getInputStream(), System.out);
            return p.waitFor();
        }
    }

    // Shows output as soon as it's there, also when a line isn't complete yet, like a question
    static void copyOutput(InputStream in, PrintStream out) throws IOException {
        Reader reader = new InputStreamReader(in);
        char[] buffer = new char[8192];
        int length;
        while ((length = reader.read(buffer)) >= 0) {
            out.print(new String(buffer, 0, length));
            out.flush();
        }
    }

    // With /s cmd.exe removes the first and last quote and leaves the rest of the command alone
    private static String quoteForCmd(String command) {
        // A backslash before the last quote would make Java add another pair of quotes
        return "\"" + command + (command.endsWith("\\") ? " " : "") + "\"";
    }

    /**
     * Turns an argument into text that can be added to a command and that reaches the program
     * exactly as it was given. Tokens and paths in the argument are not replaced.
     *
     * @param arg The argument
     * @return Text to add to a command that will be passed to {@link #executeScript}
     */
    public static String literalArgument(String arg) {
        byte[] quoted = quoteArgument(arg, isWindows()).getBytes(StandardCharsets.UTF_8);
        return LITERAL_START
                + Base64.getUrlEncoder().withoutPadding().encodeToString(quoted)
                + LITERAL_END;
    }

    /**
     * Prepares one of the words of a command that was passed to jpm as separate words. A word with
     * spaces or quotes stays one word. Words that use tokens are left alone.
     *
     * @param word The word
     * @return Text to add to a command that will be passed to {@link #executeScript}
     */
    public static String commandWord(String word) {
        boolean needsQuotes = word.isEmpty() || NEEDS_QUOTES.matcher(word).find();
        return needsQuotes && !TOKEN.matcher(word).find() ? literalArgument(word) : word;
    }

    private static String restoreLiterals(String command) {
        return LITERAL.matcher(command)
                .replaceAll(
                        m ->
                                Matcher.quoteReplacement(
                                        new String(
                                                Base64.getUrlDecoder().decode(m.group(1)),
                                                StandardCharsets.UTF_8)));
    }

    static String quoteArgument(String arg, boolean windows) {
        if (!windows) {
            return SAFE_FOR_SH.matcher(arg).matches() ? arg : "'" + arg.replace("'", "'\\''") + "'";
        }
        if (SAFE_FOR_CMD.matcher(arg).matches()) {
            return arg;
        }
        // Backslashes only need to be doubled when they are followed by a quote
        String quoted =
                "\""
                        + arg.replaceAll("(\\\\*)\"", "$1$1\\\\\"").replaceAll("(\\\\+)$", "$1$1")
                        + "\"";
        if (arg.contains("\"") || arg.contains("%")) {
            // cmd.exe has its own idea of where quotes end and replaces %NAME% inside them,
            // so here every special character has to be escaped
            quoted = quoted.replaceAll("[()%!^\"<>&|]", "^$0");
        }
        return quoted;
    }

    static String suggestSubstitutions(String command) {
        if (!usingSubstitutions(command)) {
            // First try to parse the command
            CommandsParser parser = new CommandsParser(command);
            CommandsParser.Commands commands = parser.parse();
            if (commands != null) {
                command = suggestCommandsSubstitutions(commands);
            }
        }
        return command;
    }

    // Is the command using any substitutions? (we ignore {{deps}} here)
    private static boolean usingSubstitutions(String command) {
        command = command.replace("{]}", "\u0007");
        Pattern pattern = Pattern.compile("\\{([/:;~]|\\./.*|~/.*)}|@\\[.*]");
        return pattern.matcher(command).find();
    }

    private static String suggestCommandsSubstitutions(CommandsParser.Commands commands) {
        StringBuilder cmd = new StringBuilder();
        for (CommandsParser.Node node : commands.elements) {
            if (node instanceof CommandsParser.Command) {
                cmd.append(suggestCommandSubstitutions((CommandsParser.Command) node));
            } else if (node instanceof CommandsParser.Group) {
                CommandsParser.Group group = (CommandsParser.Group) node;
                String groupStr = suggestCommandsSubstitutions(group.commands);
                cmd.append("(").append(groupStr).append(")");
            } else if (node instanceof CommandsParser.Separator) {
                CommandsParser.Separator sep = (CommandsParser.Separator) node;
                if (sep.type.equals(";")) {
                    cmd.append(" {;} ");
                } else {
                    cmd.append(" ").append(sep.type).append(" ");
                }
            }
        }
        return cmd.toString();
    }

    static String suggestCommandSubstitutions(CommandsParser.Command command) {
        StringBuilder cmd = new StringBuilder();
        if (command.words.isEmpty()) {
            return "";
        }

        for (int i = 0; i < command.words.size(); i++) {
            String w = command.words.get(i);
            if (w.contains("://")) {
                // A web address looks like a relative path, but isn't one
                continue;
            }
            if (OPTION.matcher(w).find()) {
                command.words.set(i, suggestOptionSubstitution(w));
                continue;
            }
            String neww = suggestClassPathSubstitution(w);
            if (neww == null) {
                neww = suggestPathSubstitution(w);
            }
            if (neww != null) {
                command.words.set(i, neww);
            }
        }

        // For commands that support class paths, we look for {{deps}} and
        // suggest putting @[ ... ] around the entire argument
        for (int i = 0; i < command.words.size(); i++) {
            String w = command.words.get(i);
            String neww = null;
            if (i == 0) {
                if (w.startsWith("@")) {
                    neww = w.substring(1);
                } else if (supportsArgsFiles(w)) {
                    neww = w;
                }
            } else if (w.contains("{{deps}}")) {
                // Let's add @[ ... ] around the entire argument
                neww = "@[" + w.replace("]", "{]}") + "]";
            }
            if (neww != null) {
                command.words.set(i, neww);
            }
        }

        String commandStr = String.join(" ", command.words);
        cmd.append(commandStr);
        return cmd.toString();
    }

    private static boolean supportsArgsFiles(String cmd) {
        Path p = FileUtils.safePath(cmd);
        if (p == null) {
            return false;
        }
        String name = p.getFileName().toString().toLowerCase(Locale.ENGLISH);
        if (name.endsWith(".exe") || name.endsWith(".bat") || name.endsWith(".cmd")) {
            name = name.substring(0, name.lastIndexOf('.'));
        }
        return name.equals("java")
                || name.equals("javac")
                || name.equals("javadoc")
                || name.equals("javap")
                || name.equals("jdeps")
                || name.equals("jmod");
    }

    // The value of an option can be anything, like in -Dtype=application/json, so it's only
    // changed when it is certain to be a class path
    private static String suggestOptionSubstitution(String option) {
        int valueStart = option.indexOf('=') + 1;
        String value = option.substring(valueStart);
        if (valueStart == 0 || !value.contains("{{deps}}")) {
            return option;
        }
        String classpath = suggestClassPathSubstitution(value);
        return classpath == null ? option : option.substring(0, valueStart) + classpath;
    }

    private static String suggestPathSubstitution(String path) {
        Path p = FileUtils.safePath(path);
        if (p == null || p.isAbsolute() || p.getNameCount() < 2) {
            return null;
        }
        // Looks like a relative path, let's suggest {./...} or {~/...}
        if (p.startsWith("~")) {
            // Do nothing
        } else if (!p.startsWith(".")) {
            path = "./" + path;
        }
        return "{" + path + "}";
    }

    private static String suggestClassPathSubstitution(String classpath) {
        String[] parts = classpath.split(":");
        if (parts.length <= 1) {
            return null;
        }
        // First see if this plausibly looks like a classpath
        // This requires at least one part to be a relative path with
        // at least two parts (i.e. have at least one / in it)
        // This does mean that it won't suggest substitutions for
        // classpaths that are all single-name parts (e.g. "lib:ext").
        if (!classpath.contains("{{deps}}")) {
            boolean hasAtLeastOneComplexPart = false;
            for (String path : parts) {
                Path p = FileUtils.safePath(path);
                if (p == null || p.isAbsolute()) {
                    return null;
                }
                if (p.getNameCount() >= 2) {
                    hasAtLeastOneComplexPart = true;
                }
            }
            if (!hasAtLeastOneComplexPart) {
                return null;
            }
        }
        // Now do the actual conversion
        StringBuilder sb = new StringBuilder();
        for (String path : parts) {
            Path p = FileUtils.safePath(path);
            if (sb.length() == 0) {
                // Looks like a relative path, let's suggest {./...} or {~/...}
                if (p.startsWith("~")) {
                    // Do nothing
                } else if (!p.startsWith(".")) {
                    sb.append("./");
                }
            } else {
                sb.append(":");
            }
            sb.append(path);
        }
        return "{" + sb.toString() + "}";
    }

    /**
     * Processes a command by performing variable substitution and path conversion.
     *
     * @param command The raw command
     * @param classpath The classpath to use for {{deps}} substitution
     * @param argsFileCreator A function that creates an args file given its content, or null to not
     *     use args files
     * @return The processed command
     */
    static String processCommand(
            String command, List<Path> classpath, Function<String, Path> argsFileCreator) {
        String result = command;

        // Substitute {{deps}} with the classpath
        result = substituteDeps(result, classpath);

        // Find all occurrences of {./...} and {~/...} and replace them with os paths
        // This also handles classpath constructs with multiple paths separated by :
        result = substitutePaths(result);

        // Special replacements for dealing with paths and classpath separators
        // in a cross-platform way
        result = result.replace("{/}", File.separator);
        result = result.replace("{:}", File.pathSeparator);
        result =
                result.replace(
                        "{~}",
                        isWindows() ? Paths.get(System.getProperty("user.home")).toString() : "~");

        // Special replacement {;} for dealing with multi-command actions in a
        // cross-platform way
        result = result.replace("{;}", isWindows() ? "&" : ";");

        // Now we go look for any @[ ... ] and write the contents to an args file
        // replacing the construct with an @ followed by the args file path
        Function<String, Path> creator =
                argsFileCreator == null
                        ? null
                        : content -> argsFileCreator.apply(restoreLiterals(content));
        result = substituteArgsFiles(result, creator);

        return restoreLiterals(result);
    }

    private static String substituteDeps(String command, List<Path> classpath) {
        if (command.contains("{{deps}}")) {
            String classpathStr = "";
            if (classpath != null && !classpath.isEmpty()) {
                classpathStr =
                        classpath.stream()
                                .map(Path::toString)
                                .collect(Collectors.joining(File.pathSeparator));
            }
            command = command.replace("{{deps}}", classpathStr);
        }
        return command;
    }

    private static String substitutePaths(String command) {
        Pattern pattern = Pattern.compile("\\{([.~]/[^}]*)}");
        Matcher matcher = pattern.matcher(command);
        StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            String path = matcher.group(1);
            String replacedPath;
            if (isWindows()) {
                String[] cp = path.split(":");
                replacedPath =
                        Arrays.stream(cp)
                                .map(
                                        p -> {
                                            if (p.startsWith("~/")) {
                                                return Paths.get(
                                                                System.getProperty("user.home"),
                                                                p.substring(2))
                                                        .toString();
                                            } else {
                                                return Paths.get(p).toString();
                                            }
                                        })
                                .collect(Collectors.joining(File.pathSeparator));
            } else {
                // If we're not on Windows, we assume the path is already correct
                replacedPath = path;
            }
            matcher.appendReplacement(sb, Matcher.quoteReplacement(replacedPath));
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    private static String substituteArgsFiles(
            String command, Function<String, Path> argsFileCreator) {
        // First we replace any {]} with a placeholder to avoid messing up the regex
        String tmpCommand = command.replace("{]}", "\u0007");
        // Now we go look for any @[ ... ] and write the contents to an args file
        // replacing the construct with an @ followed by the args file path
        Pattern pattern = Pattern.compile("@\\[([^]]*)]");
        Matcher matcher = pattern.matcher(tmpCommand);
        StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            // Extract the contents inside @[ ... ]
            String argsContent = matcher.group(1).trim().replace("\u0007", "]");
            if (argsFileCreator != null) {
                // Write contents to a file and replace @[ ... ] with @<args-file-path>
                String path = argsFileCreator.apply(argsContent).toString();
                matcher.appendReplacement(sb, Matcher.quoteReplacement("@" + path));
            } else {
                // Just remove the @[ ... ] and keep the contents as-is
                matcher.appendReplacement(sb, Matcher.quoteReplacement(argsContent));
            }
        }
        matcher.appendTail(sb);
        String result = sb.toString();
        // Now we put back any ] we might have had
        result = result.replace("\u0007", "]");
        return result;
    }

    /** Checks if the current operating system is Windows. */
    public static boolean isWindows() {
        String os =
                System.getProperty("os.name")
                        .toLowerCase(Locale.ENGLISH)
                        .replaceAll("[^a-z0-9]+", "");
        return os.startsWith("win");
    }

    static class ArgsFiles implements AutoCloseable {
        final List<Path> files = new ArrayList<>();

        public Path create(String content) {
            try {
                File argsFile = File.createTempFile("jpm-args-", ".txt");
                argsFile.deleteOnExit();
                Path path = argsFile.toPath();
                Files.write(path, content.getBytes());
                files.add(path);
                return path;
            } catch (IOException e) {
                throw new RuntimeException("Failed to create args file", e);
            }
        }

        @Override
        public void close() {
            for (Path file : files) {
                try {
                    Files.deleteIfExists(file);
                } catch (IOException e) {
                    // Ignore
                }
            }
            files.clear();
        }
    }
}
