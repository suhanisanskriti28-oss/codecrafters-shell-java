import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

class JobInfo {
    int jobNumber;
    long pid;
    String command;
    Process process;

    JobInfo(int jobNumber, long pid, String command, Process process) {
        this.jobNumber = jobNumber;
        this.pid = pid;
        this.command = command;
        this.process = process;
    }
}

public class Main {
    private static String currentDirectory = System.getProperty("user.dir");
    private static int nextJobNumber = 1;
    private static List<JobInfo> jobs = new ArrayList<>();

    private static boolean isBuiltin(String cmd) {
        return cmd.equals("echo")
                || cmd.equals("exit")
                || cmd.equals("type")
                || cmd.equals("pwd")
                || cmd.equals("cd")
                || cmd.equals("jobs");
    }

    private static int getNextJobNumber() {
        boolean[] used = new boolean[jobs.size() + 2];
        for (JobInfo job : jobs) {
            if (job.jobNumber > 0 && job.jobNumber < used.length) {
                used[job.jobNumber] = true;
            }
        }
        for (int i = 1; i < used.length; i++) {
            if (!used[i]) {
                return i;
            }
        }
        return jobs.size() + 1;
    }

    private static List<String> parseArguments(String input) {
        List<String> args = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inSingleQuote = false;
        boolean inDoubleQuote = false;
        boolean escaped = false;

        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);

            if (escaped) {
                current.append(c);
                escaped = false;
            } else if (c == '\\' && inDoubleQuote && !inSingleQuote) {
                if (i + 1 < input.length()) {
                    char next = input.charAt(i + 1);
                    if (next == '"' || next == '\\') {
                        current.append(next);
                        i++;
                        continue;
                    }
                }
                current.append('\\');
            } else if (c == '\\' && !inSingleQuote && !inDoubleQuote) {
                escaped = true;
            } else if (c == '\'' && !inDoubleQuote) {
                inSingleQuote = !inSingleQuote;
            } else if (c == '"' && !inSingleQuote) {
                inDoubleQuote = !inDoubleQuote;
            } else if (Character.isWhitespace(c) && !inSingleQuote && !inDoubleQuote) {
                if (current.length() > 0) {
                    args.add(current.toString());
                    current = new StringBuilder();
                }
            } else {
                current.append(c);
            }
        }

        if (escaped) {
            current.append('\\');
        }

        if (current.length() > 0) {
            args.add(current.toString());
        }

        return args;
    }

    private static File resolvePath(String path) {
        File file = new File(path);
        return file.isAbsolute() ? file : new File(currentDirectory, path);
    }

    private static class Redirects {
        File stdoutFile;
        boolean stdoutAppend;
        File stderrFile;
        boolean stderrAppend;
    }

    private static Redirects extractRedirects(List<String> tokens) {
        Redirects redirects = new Redirects();

        for (int i = 0; i < tokens.size(); ) {
            String tok = tokens.get(i);
            String filename = null;
            if (tok.equals(">") || tok.equals("1>")) {
                if (i + 1 < tokens.size()) {
                    filename = tokens.get(i + 1);
                    tokens.remove(i + 1);
                }
                tokens.remove(i);
                redirects.stdoutFile = filename != null ? resolvePath(filename) : null;
                redirects.stdoutAppend = false;
                continue;
            }
            if (tok.equals(">>") || tok.equals("1>>")) {
                if (i + 1 < tokens.size()) {
                    filename = tokens.get(i + 1);
                    tokens.remove(i + 1);
                }
                tokens.remove(i);
                redirects.stdoutFile = filename != null ? resolvePath(filename) : null;
                redirects.stdoutAppend = true;
                continue;
            }
            if (tok.equals("2>")) {
                if (i + 1 < tokens.size()) {
                    filename = tokens.get(i + 1);
                    tokens.remove(i + 1);
                }
                tokens.remove(i);
                redirects.stderrFile = filename != null ? resolvePath(filename) : null;
                redirects.stderrAppend = false;
                continue;
            }
            if (tok.equals("2>>")) {
                if (i + 1 < tokens.size()) {
                    filename = tokens.get(i + 1);
                    tokens.remove(i + 1);
                }
                tokens.remove(i);
                redirects.stderrFile = filename != null ? resolvePath(filename) : null;
                redirects.stderrAppend = true;
                continue;
            }
            if (tok.startsWith("1>>") && tok.length() > 3) {
                filename = tok.substring(3);
                tokens.remove(i);
                redirects.stdoutFile = resolvePath(filename);
                redirects.stdoutAppend = true;
                continue;
            }
            if (tok.startsWith(">>") && tok.length() > 2) {
                filename = tok.substring(2);
                tokens.remove(i);
                redirects.stdoutFile = resolvePath(filename);
                redirects.stdoutAppend = true;
                continue;
            }
            if (tok.startsWith("2>>") && tok.length() > 3) {
                filename = tok.substring(3);
                tokens.remove(i);
                redirects.stderrFile = resolvePath(filename);
                redirects.stderrAppend = true;
                continue;
            }
            if (tok.startsWith("2>") && tok.length() > 2) {
                filename = tok.substring(2);
                tokens.remove(i);
                redirects.stderrFile = resolvePath(filename);
                redirects.stderrAppend = false;
                continue;
            }
            if (tok.startsWith("1>") && tok.length() > 2) {
                filename = tok.substring(2);
                tokens.remove(i);
                redirects.stdoutFile = resolvePath(filename);
                redirects.stdoutAppend = false;
                continue;
            }
            if (tok.startsWith(">") && tok.length() > 1) {
                filename = tok.substring(1);
                tokens.remove(i);
                redirects.stdoutFile = resolvePath(filename);
                redirects.stdoutAppend = false;
                continue;
            }
            i++;
        }

        return redirects;
    }

    private static String findExecutable(String cmd) {
        String path = System.getenv("PATH");
        if (path == null || path.isEmpty()) {
            return null;
        }

        String[] directories = path.split(File.pathSeparator);
        for (String dir : directories) {
            File file = new File(dir, cmd);
            if (file.exists() && file.canExecute()) {
                return file.getAbsolutePath();
            }
        }
        return null;
    }

    private static ProcessBuilder createProcessBuilder(String[] cmdParts) {
        String executablePath = findExecutable(cmdParts[0]);
        if (executablePath == null) {
            return null;
        }

        File execFile = new File(executablePath);
        String execDir = execFile.getParent();

        ProcessBuilder pb = new ProcessBuilder(cmdParts);
        String currentPath = System.getenv("PATH");
        String newPath = execDir + File.pathSeparator + currentPath;
        pb.environment().put("PATH", newPath);
        pb.directory(new File(currentDirectory));
        return pb;
    }

    private static void executeExternalCommand(
            String[] cmdParts,
            File outputFile,
            boolean outputAppend,
            File errorFile,
            boolean errorAppend,
            boolean isBackground,
            String originalCommand)
            throws IOException, InterruptedException {
        ProcessBuilder pb = createProcessBuilder(cmdParts);
        if (pb == null) {
            System.err.println(cmdParts[0] + ": command not found");
            return;
        }

        if (outputFile != null) {
            pb.redirectOutput(
                    outputAppend
                            ? ProcessBuilder.Redirect.appendTo(outputFile)
                            : ProcessBuilder.Redirect.to(outputFile));
        } else {
            pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
        }
        if (errorFile != null) {
            pb.redirectError(
                    errorAppend
                            ? ProcessBuilder.Redirect.appendTo(errorFile)
                            : ProcessBuilder.Redirect.to(errorFile));
        } else {
            pb.redirectError(ProcessBuilder.Redirect.INHERIT);
        }
        Process process = pb.start();

        if (isBackground) {
            long pid = process.pid();
            int jobNumber = getNextJobNumber();
            JobInfo job = new JobInfo(jobNumber, pid, originalCommand, process);
            jobs.add(job);
            System.out.println("[" + jobNumber + "] " + pid);
        } else {
            process.waitFor();
        }
    }

    private static Thread connectStreams(java.io.InputStream from, java.io.OutputStream to) {
        Thread t =
                new Thread(
                        () -> {
                            try (java.io.InputStream source = from;
                                    java.io.OutputStream sink = to) {
                                byte[] buffer = new byte[8192];
                                int read;
                                while ((read = source.read(buffer)) != -1) {
                                    sink.write(buffer, 0, read);
                                    sink.flush();
                                }
                            } catch (IOException ignored) {
                            }
                        });
        t.start();
        return t;
    }

    private static void executePipeline(
            String[] leftCmd,
            Redirects leftRedirects,
            String[] rightCmd,
            Redirects rightRedirects,
            boolean isBackground,
            String originalCommand)
            throws IOException, InterruptedException {
        ProcessBuilder leftPb = createProcessBuilder(leftCmd);
        ProcessBuilder rightPb = createProcessBuilder(rightCmd);
        if (leftPb == null) {
            System.err.println(leftCmd[0] + ": command not found");
            return;
        }
        if (rightPb == null) {
            System.err.println(rightCmd[0] + ": command not found");
            return;
        }

        leftPb.redirectOutput(ProcessBuilder.Redirect.PIPE);
        if (leftRedirects.stderrFile != null) {
            leftPb.redirectError(
                    leftRedirects.stderrAppend
                            ? ProcessBuilder.Redirect.appendTo(leftRedirects.stderrFile)
                            : ProcessBuilder.Redirect.to(leftRedirects.stderrFile));
        } else {
            leftPb.redirectError(ProcessBuilder.Redirect.INHERIT);
        }

        rightPb.redirectInput(ProcessBuilder.Redirect.PIPE);
        if (rightRedirects.stdoutFile != null) {
            rightPb.redirectOutput(
                    rightRedirects.stdoutAppend
                            ? ProcessBuilder.Redirect.appendTo(rightRedirects.stdoutFile)
                            : ProcessBuilder.Redirect.to(rightRedirects.stdoutFile));
        } else {
            rightPb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
        }
        if (rightRedirects.stderrFile != null) {
            rightPb.redirectError(
                    rightRedirects.stderrAppend
                            ? ProcessBuilder.Redirect.appendTo(rightRedirects.stderrFile)
                            : ProcessBuilder.Redirect.to(rightRedirects.stderrFile));
        } else {
            rightPb.redirectError(ProcessBuilder.Redirect.INHERIT);
        }

        Process leftProcess = leftPb.start();
        Process rightProcess = rightPb.start();

        Thread pumpThread =
                connectStreams(leftProcess.getInputStream(), rightProcess.getOutputStream());

        if (isBackground) {
            long pid = rightProcess.pid();
            int jobNumber = getNextJobNumber();
            JobInfo job = new JobInfo(jobNumber, pid, originalCommand, rightProcess);
            jobs.add(job);
            System.out.println("[" + jobNumber + "] " + pid);
        } else {
            // Wait for both processes and the pump thread to finish.
            // leftProcess's stdin is not used (we don't write to it), so close it.
            leftProcess.getOutputStream().close();
            // Wait for left process to finish producing output
            leftProcess.waitFor();
            // Wait for the pump thread to flush all data into right process's stdin
            try {
                pumpThread.join();
            } catch (InterruptedException ignored) {
            }
            // Now wait for right process to consume all data
            rightProcess.waitFor();
        }
    }

    private static void runBuiltin(
            List<String> tokens,
            File outputFile,
            boolean outputAppend,
            File errorFile,
            boolean errorAppend)
            throws IOException {
        String cmd = tokens.get(0);
        PrintStream originalOut = System.out;
        PrintStream originalErr = System.err;
        PrintStream fileOut = null;
        PrintStream fileErr = null;
        try {
            if (outputFile != null) {
                fileOut = new PrintStream(new FileOutputStream(outputFile, outputAppend));
                System.setOut(fileOut);
            }
            if (errorFile != null) {
                fileErr = new PrintStream(new FileOutputStream(errorFile, errorAppend));
                System.setErr(fileErr);
            }
            switch (cmd) {
                case "echo" -> {
                    List<String> echoArgs =
                            tokens.size() > 1 ? tokens.subList(1, tokens.size()) : List.of();
                    System.out.println(String.join(" ", echoArgs));
                }
                case "type" -> {
                    if (tokens.size() < 2) {
                        break;
                    }
                    String arg = tokens.get(1);
                    if (isBuiltin(arg)) {
                        System.out.println(arg + " is a shell builtin");
                    } else {
                        String executablePath = findExecutable(arg);
                        if (executablePath != null) {
                            System.out.println(arg + " is " + executablePath);
                        } else {
                            System.err.println(arg + ": not found");
                        }
                    }
                }
                case "pwd" -> System.out.println(currentDirectory);
                case "cd" -> {
                    if (tokens.size() < 2) {
                        break;
                    }
                    String path = tokens.get(1);
                    if (path.equals("~") || path.startsWith("~/")) {
                        String homeDir = System.getenv("HOME");
                        if (homeDir != null) {
                            if (path.equals("~")) {
                                path = homeDir;
                            } else {
                                path = homeDir + path.substring(1);
                            }
                        }
                    }
                    File targetDir =
                            new File(path).isAbsolute()
                                    ? new File(path)
                                    : new File(currentDirectory, path);
                    try {
                        String resolvedPath = targetDir.getCanonicalPath();
                        File resolvedDir = new File(resolvedPath);
                        if (resolvedDir.exists() && resolvedDir.isDirectory()) {
                            currentDirectory = resolvedPath;
                        } else {
                            System.err.println("cd: " + path + ": No such file or directory");
                        }
                    } catch (IOException e) {
                        System.err.println("cd: " + path + ": No such file or directory");
                    }
                }
                case "jobs" -> {
                    // Display all jobs in job number order with markers based on current list
                    List<JobInfo> toRemove = new ArrayList<>();
                    int jobCount = jobs.size();
                    for (int i = 0; i < jobCount; i++) {
                        JobInfo job = jobs.get(i);
                        boolean isAlive = isProcessAlive(job.process);
                        String status = isAlive ? "Running" : "Done";
                        String paddedStatus = String.format("%-24s", status);

                        // Calculate marker based on position in current list
                        char marker;
                        if (i == jobCount - 1) {
                            marker = '+';
                        } else if (i == jobCount - 2) {
                            marker = '-';
                        } else {
                            marker = ' ';
                        }

                        String displayCommand = job.command;
                        if (!isAlive) {
                            // Remove trailing " &" for Done jobs
                            if (displayCommand.endsWith(" &")) {
                                displayCommand =
                                        displayCommand.substring(0, displayCommand.length() - 2);
                            }
                            toRemove.add(job);
                        }
                        System.out.println(
                                "["
                                        + job.jobNumber
                                        + "]"
                                        + marker
                                        + "  "
                                        + paddedStatus
                                        + displayCommand);
                    }
                    // Remove completed jobs after displaying all
                    for (JobInfo job : toRemove) {
                        jobs.remove(job);
                    }
                }
            }
        } finally {
            if (fileOut != null) {
                fileOut.close();
                System.setOut(originalOut);
            }
            if (fileErr != null) {
                fileErr.close();
                System.setErr(originalErr);
            }
        }
    }

    private static boolean isProcessAlive(Process process) {
        try {
            // Non-blocking check: if waitFor returns true, process has exited
            return !process.waitFor(0, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            // If interrupted, assume still alive
            return true;
        }
    }

    private static void reapJobs() {
        List<JobInfo> toRemove = new ArrayList<>();
        int jobCount = jobs.size();
        for (int i = 0; i < jobCount; i++) {
            JobInfo job = jobs.get(i);
            boolean isAlive = isProcessAlive(job.process);
            if (!isAlive) {
                String status = "Done";
                String paddedStatus = String.format("%-24s", status);
                char marker;
                if (i == jobCount - 1) {
                    marker = '+';
                } else if (i == jobCount - 2) {
                    marker = '-';
                } else {
                    marker = ' ';
                }
                String displayCommand = job.command;
                if (displayCommand.endsWith(" &")) {
                    displayCommand = displayCommand.substring(0, displayCommand.length() - 2);
                }
                System.out.println(
                        "[" + job.jobNumber + "]" + marker + "  " + paddedStatus + displayCommand);
                toRemove.add(job);
            }
        }
        for (JobInfo job : toRemove) {
            jobs.remove(job);
        }
    }

    private static void displayJobs() {
        int jobCount = jobs.size();
        for (int i = 0; i < jobCount; i++) {
            JobInfo job = jobs.get(i);
            String status = "Running";
            String paddedStatus = String.format("%-24s", status);
            char marker;
            if (i == jobCount - 1) {
                marker = '+';
            } else if (i == jobCount - 2) {
                marker = '-';
            } else {
                marker = ' ';
            }
            System.out.println(
                    "[" + job.jobNumber + "]" + marker + "  " + paddedStatus + job.command);
        }
    }

    public static void main(String[] args) throws IOException, InterruptedException {
        BufferedReader reader = new BufferedReader(new InputStreamReader(System.in));

        while (true) {
            reapJobs();
            System.out.print("$ ");
            System.out.flush();

            String command = reader.readLine();

            if (command == null) {
                break;
            }

            command = command.trim();
            if (command.isEmpty()) {
                continue;
            }

            List<String> tokens = parseArguments(command);

            // Check for background execution indicator (&)
            boolean isBackground = false;
            if (!tokens.isEmpty() && tokens.get(tokens.size() - 1).equals("&")) {
                tokens.remove(tokens.size() - 1);
                isBackground = true;
            }

            // Build the display command string before extracting redirects (for job tracking)
            String displayCommand = String.join(" ", tokens);
            if (isBackground) {
                displayCommand = displayCommand + " &";
            }

            // Detect pipe FIRST — before extractRedirects — so redirect tokens on
            // each pipeline segment are not stripped prematurely from the wrong segment.
            int pipeIndex = -1;
            for (int pi = 0; pi < tokens.size(); pi++) {
                if (tokens.get(pi).equals("|")) {
                    pipeIndex = pi;
                    break;
                }
            }

            if (tokens.isEmpty()) {
                continue;
            }

            String first = tokens.get(0);
            if (first.equals("exit")) {
                break;
            }

            if (pipeIndex != -1) {
                // Pipeline: split on "|" and extract redirects independently per segment.
                List<String> leftTokens = new ArrayList<>(tokens.subList(0, pipeIndex));
                List<String> rightTokens =
                        new ArrayList<>(tokens.subList(pipeIndex + 1, tokens.size()));
                Redirects leftRedirects = extractRedirects(leftTokens);
                Redirects rightRedirects = extractRedirects(rightTokens);
                String[] leftCmdParts = leftTokens.toArray(new String[0]);
                String[] rightCmdParts = rightTokens.toArray(new String[0]);
                executePipeline(
                        leftCmdParts,
                        leftRedirects,
                        rightCmdParts,
                        rightRedirects,
                        isBackground,
                        displayCommand);
            } else {
                // No pipe — extract redirects for the whole command then dispatch.
                Redirects redirects = extractRedirects(tokens);
                File outputFile = redirects.stdoutFile;
                boolean outputAppend = redirects.stdoutAppend;
                File errorFile = redirects.stderrFile;
                if (tokens.isEmpty()) {
                    continue;
                }
                if (isBuiltin(first)) {
                    runBuiltin(tokens, outputFile, outputAppend, errorFile, redirects.stderrAppend);
                } else {
                    String[] cmdParts = tokens.toArray(new String[0]);
                    executeExternalCommand(
                            cmdParts,
                            outputFile,
                            outputAppend,
                            errorFile,
                            redirects.stderrAppend,
                            isBackground,
                            displayCommand);
                }
            }
        }
    }
}