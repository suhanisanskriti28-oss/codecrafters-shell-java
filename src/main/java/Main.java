import org.jline.reader.Candidate;
import org.jline.reader.Completer;
import org.jline.reader.LineReader;
import org.jline.reader.LineReaderBuilder;
import org.jline.reader.ParsedLine;
import org.jline.reader.impl.DefaultParser;
import org.jline.terminal.Terminal;
import org.jline.terminal.TerminalBuilder;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// Custom completer with longest common prefix logic
class BuiltinCompleter implements Completer {
    private String lastWord = null;
    private int matchCount = 0;

    private String findLongestCommonPrefix(List<String> matches) {
        if (matches.isEmpty()) return "";
        if (matches.size() == 1) return matches.get(0);

        String first = matches.get(0);
        int minLength = first.length();

        // Find minimum length among all matches
        for (String match : matches) {
            minLength = Math.min(minLength, match.length());
        }

        // Find the longest common prefix
        for (int i = 0; i < minLength; i++) {
            char c = first.charAt(i);
            for (String match : matches) {
                if (match.charAt(i) != c) {
                    return first.substring(0, i);
                }
            }
        }

        return first.substring(0, minLength);
    }

    @Override
    public void complete(LineReader reader, ParsedLine line, List<Candidate> candidates) {
        String word = line.word();
        int wordIndex = line.wordIndex();

        // If the word changed, reset the state
        if (!word.equals(lastWord)) {
            lastWord = word;
            matchCount = 0;
        }

        boolean found = false;
        Set<String> addedCandidates = new HashSet<>();
        List<String> allMatches = new ArrayList<>();

        // If completing an argument (wordIndex > 0), perform filename completion
        if (wordIndex > 0) {
            try {
                // Check for nested path (contains '/')
                int lastSlash = word.lastIndexOf('/');
                String dirPath = null;
                String prefix = word;
                if (lastSlash >= 0) {
                    dirPath = word.substring(0, lastSlash + 1); // keep trailing /
                    prefix = word.substring(lastSlash + 1);
                }

                File baseDir;
                if (dirPath != null) {
                    // resolve relative to current working directory
                    File resolved = new File(System.getProperty("user.dir"), dirPath);
                    baseDir = resolved;
                } else {
                    baseDir = new File(System.getProperty("user.dir"));
                }

                if (baseDir.exists() && baseDir.isDirectory()) {
                    File[] files = baseDir.listFiles();
                    List<File> fileMatches = new ArrayList<>();
                    if (files != null) {
                        for (File f : files) {
                            if (f.getName().startsWith(prefix)) {
                                fileMatches.add(f);
                            }
                        }
                    }

                    if (fileMatches.size() == 1) {
                        File matched = fileMatches.get(0);
                        String match = matched.getName();
                        String completion = (dirPath != null ? dirPath : "") + match;
                        if (matched.isDirectory()) {
                            // Directory: append trailing slash and do NOT add a space
                            candidates.add(
                                    new Candidate(
                                            completion + "/",
                                            completion + "/",
                                            null,
                                            null,
                                            "",
                                            null,
                                            false));
                        } else {
                            // File: complete to filename (JLine will add space)
                            candidates.add(new Candidate(completion));
                        }
                    } else if (fileMatches.size() > 1) {
                        // Multiple matches: compute longest common prefix (LCP) of entry names
                        List<String> rawNames = new ArrayList<>();
                        for (File f : fileMatches) {
                            rawNames.add(f.getName());
                        }
                        Collections.sort(rawNames);
                        String lcp = findLongestCommonPrefix(rawNames);
                        if (lcp.length() > prefix.length()) {
                            // There's a longer common prefix: complete to LCP (no space or slash)
                            String completion = (dirPath != null ? dirPath : "") + lcp;
                            candidates.add(
                                    new Candidate(
                                            completion, completion, null, null, "", null, false));
                        } else {
                            // No longer LCP: bell on first TAB, list on subsequent TABs
                            List<String> names = new ArrayList<>();
                            for (File f : fileMatches) {
                                String n = f.getName();
                                if (f.isDirectory()) n = n + "/";
                                names.add(n);
                            }
                            Collections.sort(names);
                            if (matchCount == 0) {
                                System.out.print("\u0007");
                                System.out.flush();
                                matchCount++;
                            } else {
                                System.out.println();
                                String listing = String.join("  ", names);
                                System.out.println(listing);
                                System.out.print("$ " + line.line());
                                System.out.flush();
                                matchCount++;
                            }
                        }
                    } else if (fileMatches.isEmpty()) {
                        // No filename matches: ring bell
                        System.out.print("\u0007");
                        System.out.flush();
                    }
                } else {
                    // directory doesn't exist: ring bell
                    System.out.print("\u0007");
                    System.out.flush();
                }
            } catch (Exception e) {
                // ignore
            }
            return;
        }

        // Check for builtin commands
        if ("echo".startsWith(word)) {
            allMatches.add("echo");
            addedCandidates.add("echo");
            found = true;
        }

        if ("exit".startsWith(word)) {
            allMatches.add("exit");
            addedCandidates.add("exit");
            found = true;
        }

        // Check for executables in PATH
        String pathEnv = System.getenv("PATH");
        if (pathEnv != null) {
            String[] paths = pathEnv.split(File.pathSeparator);
            for (String p : paths) {
                try {
                    File dir = new File(p);
                    if (dir.isDirectory()) {
                        File[] files = dir.listFiles();
                        if (files != null) {
                            for (File file : files) {
                                String fileName = file.getName();
                                if (fileName.startsWith(word)
                                        && file.isFile()
                                        && file.canExecute()) {
                                    if (!addedCandidates.contains(fileName)) {
                                        allMatches.add(fileName);
                                        addedCandidates.add(fileName);
                                        found = true;
                                    }
                                }
                            }
                        }
                    }
                } catch (Exception e) {
                    // Ignore directories that can't be read
                }
            }
        }

        // Sort matches alphabetically
        Collections.sort(allMatches);

        // Handle completions
        if (!found && !word.isEmpty()) {
            // No matches: ring bell
            System.out.print("\u0007");
            System.out.flush();
        } else if (found && allMatches.size() > 1) {
            // Multiple matches: complete to longest common prefix
            String lcp = findLongestCommonPrefix(allMatches);
            if (!lcp.equals(word)) {
                // LCP is different from current word, complete to it without space
                // Constructor: value, display, group, description, suffix, key, complete
                candidates.add(new Candidate(lcp, lcp, null, null, "", null, false));
            } else {
                // LCP equals current word, ring bell and show options on second TAB
                if (matchCount == 0) {
                    System.out.print("\u0007");
                    System.out.flush();
                    matchCount++;
                } else {
                    System.out.println();
                    String listing = String.join("  ", allMatches);
                    System.out.println(listing);
                    System.out.print("$ " + word);
                    System.out.flush();
                    matchCount++;
                }
            }
        } else if (found && allMatches.size() == 1) {
            // Single match: return as-is (JLine adds space automatically)
            candidates.add(new Candidate(allMatches.get(0)));
        }
    }
}

public class Main {
    static class Job {
        int id;
        long pid;
        Process p;
        String command;
        String status;

        public Job(int id, long pid, Process p, String command, String status) {
            this.id = id;
            this.pid = pid;
            this.p = p;
            this.command = command;
            this.status = status;
        }
    }

    private static List<Job> backgroundJobs = new ArrayList<>();

    private static List<String> parseInput(String input) {
        List<String> args = new ArrayList<>();
        StringBuilder currentArg = new StringBuilder();
        boolean inSingleQuotes = false;
        boolean inDoubleQuotes = false;
        boolean hasCurrentArg = false;

        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);

            if (c == '\\' && !inSingleQuotes && !inDoubleQuotes) {
                if (i + 1 < input.length()) {
                    currentArg.append(input.charAt(i + 1));
                    hasCurrentArg = true;
                    i++;
                }
            } else if (c == '\\' && inDoubleQuotes) {
                if (i + 1 < input.length()) {
                    char nextC = input.charAt(i + 1);
                    if (nextC == '"'
                            || nextC == '\\'
                            || nextC == '$'
                            || nextC == '\n'
                            || nextC == '`') {
                        currentArg.append(nextC);
                        i++;
                    } else {
                        currentArg.append(c);
                    }
                    hasCurrentArg = true;
                } else {
                    currentArg.append(c);
                    hasCurrentArg = true;
                }
            } else if (c == '\'' && !inDoubleQuotes) {
                inSingleQuotes = !inSingleQuotes;
                hasCurrentArg = true;
            } else if (c == '"' && !inSingleQuotes) {
                inDoubleQuotes = !inDoubleQuotes;
                hasCurrentArg = true;
            } else if (c == ' ' && !inSingleQuotes && !inDoubleQuotes) {
                if (hasCurrentArg) {
                    args.add(currentArg.toString());
                    currentArg.setLength(0);
                    hasCurrentArg = false;
                }
            } else {
                currentArg.append(c);
                hasCurrentArg = true;
            }
        }
        if (hasCurrentArg) {
            args.add(currentArg.toString());
        }
        return args;
    }

    private static String getExecutablePath(String cmd) {
        String pathEnv = System.getenv("PATH");
        if (pathEnv != null) {
            String[] paths = pathEnv.split(File.pathSeparator);
            for (String p : paths) {
                Path path = Paths.get(p, cmd);
                if (Files.isRegularFile(path) && Files.isExecutable(path)) {
                    return path.toAbsolutePath().toString();
                }
            }
        }
        return null;
    }

    public static void main(String[] args) throws Exception {
        Terminal terminal = TerminalBuilder.builder().system(true).build();
        DefaultParser parser = new DefaultParser();
        parser.setEscapeChars(new char[0]);
        LineReader lineReader =
                LineReaderBuilder.builder()
                        .terminal(terminal)
                        .parser(parser)
                        .completer(new BuiltinCompleter())
                        .build();

        while (true) {
            String input;
            try {
                input = lineReader.readLine("$ ");
            } catch (org.jline.reader.UserInterruptException
                    | org.jline.reader.EndOfFileException e) {
                break;
            } catch (Exception e) {
                break;
            }
            if (input == null) break;
            List<String> parts = parseInput(input);
            if (parts.isEmpty()) continue;

            String redirectFile = null;
            String redirectErrorFile = null;
            boolean appendOut = false;
            boolean appendErr = false;
            for (int i = 0; i < parts.size(); i++) {
                if (parts.get(i).equals(">") || parts.get(i).equals("1>")) {
                    if (i + 1 < parts.size()) {
                        redirectFile = parts.get(i + 1);
                        appendOut = false;
                        parts.remove(i);
                        parts.remove(i);
                        i--;
                    }
                } else if (parts.get(i).equals(">>") || parts.get(i).equals("1>>")) {
                    if (i + 1 < parts.size()) {
                        redirectFile = parts.get(i + 1);
                        appendOut = true;
                        parts.remove(i);
                        parts.remove(i);
                        i--;
                    }
                } else if (parts.get(i).equals("2>")) {
                    if (i + 1 < parts.size()) {
                        redirectErrorFile = parts.get(i + 1);
                        appendErr = false;
                        parts.remove(i);
                        parts.remove(i);
                        i--;
                    }
                } else if (parts.get(i).equals("2>>")) {
                    if (i + 1 < parts.size()) {
                        redirectErrorFile = parts.get(i + 1);
                        appendErr = true;
                        parts.remove(i);
                        parts.remove(i);
                        i--;
                    }
                }
            }
            if (parts.isEmpty()) continue;

            // Check for & token (background job)
            boolean isBackground = false;
            if (!parts.isEmpty() && parts.get(parts.size() - 1).equals("&")) {
                isBackground = true;
                parts.remove(parts.size() - 1);
            }
            if (parts.isEmpty()) continue;

            java.io.PrintStream originalOut = System.out;
            if (redirectFile != null) {
                try {
                    File file = new File(redirectFile);
                    if (file.getParentFile() != null) {
                        file.getParentFile().mkdirs();
                    }
                    System.setOut(
                            new java.io.PrintStream(new java.io.FileOutputStream(file, appendOut)));
                } catch (Exception e) {
                    originalOut.println("Error: " + e.getMessage());
                }
            }

            if (redirectErrorFile != null) {
                try {
                    File file = new File(redirectErrorFile);
                    if (file.getParentFile() != null) {
                        file.getParentFile().mkdirs();
                    }
                    new java.io.FileOutputStream(file, appendErr).close();
                } catch (Exception e) {
                    originalOut.println("Error: " + e.getMessage());
                }
            }

            try {
                String cmd = parts.get(0);
                if (cmd.equals("exit")) {
                    break;
                } else if (cmd.equals("echo")) {
                    System.out.println(String.join(" ", parts.subList(1, parts.size())));
                } else if (cmd.equals("pwd")) {
                    System.out.println(System.getProperty("user.dir"));
                } else if (cmd.equals("cd")) {
                    String dir = parts.size() > 1 ? parts.get(1) : "~";
                    String resolvedDir = dir;
                    if (dir.startsWith("~")) {
                        resolvedDir = dir.replaceFirst("~", System.getenv("HOME"));
                    }
                    Path path =
                            Paths.get(System.getProperty("user.dir"))
                                    .resolve(resolvedDir)
                                    .normalize();
                    if (Files.isDirectory(path)) {
                        System.setProperty("user.dir", path.toString());
                    } else {
                        originalOut.println("cd: " + dir + ": No such file or directory");
                    }
                } else if (cmd.equals("type")) {
                    if (parts.size() < 2) continue;
                    String typeCmd = parts.get(1);
                    if (typeCmd.equals("echo")
                            || typeCmd.equals("exit")
                            || typeCmd.equals("type")
                            || typeCmd.equals("pwd")
                            || typeCmd.equals("cd")
                            || typeCmd.equals("jobs")) {
                        System.out.println(typeCmd + " is a shell builtin");
                    } else {
                        String execPath = getExecutablePath(typeCmd);
                        if (execPath != null) {
                            System.out.println(typeCmd + " is " + execPath);
                        } else {
                            originalOut.println(typeCmd + ": not found");
                        }
                    }
                } else {
                    if (cmd.equals("jobs")) {
                        List<Job> doneJobs = new ArrayList<>();
                        for (Job job : backgroundJobs) {
                            if (!job.p.isAlive()) {
                                job.status = "Done";
                                String trimmed = job.command.trim();
                                if (trimmed.endsWith("&")) {
                                    job.command = trimmed.substring(0, trimmed.length() - 1).trim();
                                }
                                doneJobs.add(job);
                            }
                        }
                        for (int i = 0; i < backgroundJobs.size(); i++) {
                            Job job = backgroundJobs.get(i);
                            char marker = ' ';
                            if (i == backgroundJobs.size() - 1) {
                                marker = '+';
                            } else if (i == backgroundJobs.size() - 2) {
                                marker = '-';
                            }
                            System.out.printf(
                                    "[%d]%c  %-24s%s\n", job.id, marker, job.status, job.command);
                        }
                        backgroundJobs.removeAll(doneJobs);
                    } else {
                        String execPath = getExecutablePath(cmd);
                        if (execPath != null) {
                            try {
                                ProcessBuilder pb = new ProcessBuilder(parts);
                                pb.directory(new File(System.getProperty("user.dir")));

                                pb.redirectInput(ProcessBuilder.Redirect.INHERIT);
                                if (redirectFile != null) {
                                    if (appendOut) {
                                        pb.redirectOutput(
                                                ProcessBuilder.Redirect.appendTo(
                                                        new File(redirectFile)));
                                    } else {
                                        pb.redirectOutput(new File(redirectFile));
                                    }
                                } else {
                                    pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                                }
                                if (redirectErrorFile != null) {
                                    if (appendErr) {
                                        pb.redirectError(
                                                ProcessBuilder.Redirect.appendTo(
                                                        new File(redirectErrorFile)));
                                    } else {
                                        pb.redirectError(new File(redirectErrorFile));
                                    }
                                } else {
                                    pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                                }

                                Process p = pb.start();
                                if (isBackground) {
                                    // Background job: print job number and PID, don't wait
                                    long pid = p.pid();
                                    int jobId =
                                            backgroundJobs.isEmpty()
                                                    ? 1
                                                    : backgroundJobs.get(backgroundJobs.size() - 1)
                                                                    .id
                                                            + 1;
                                    backgroundJobs.add(new Job(jobId, pid, p, input, "Running"));
                                    originalOut.println("[" + jobId + "] " + pid);
                                } else {
                                    p.waitFor();
                                }
                            } catch (Exception e) {
                                originalOut.println(e.getMessage());
                            }
                        } else {
                            originalOut.println(cmd + ": command not found");
                        }
                    }
                }
            } finally {
                System.setOut(originalOut);
            }
        }
    }
}
