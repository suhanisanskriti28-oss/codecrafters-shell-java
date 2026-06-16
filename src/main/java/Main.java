import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Scanner;
import java.util.Set;

public class Main {
    private static final List<Job> jobs = new ArrayList<>();

    static class Job {
        int jobNumber;
        long pid;
        String command;
        Process process;

        Job(int jobNumber, long pid, String command, Process process) {
            this.jobNumber = jobNumber;
            this.pid = pid;
            this.command = command;
            this.process = process;
        }
    }

    public static void main(String[] args) throws Exception {
        Scanner scanner = new Scanner(System.in);

        Set<String> builtins = Set.of("echo", "exit", "type", "pwd", "cd", "jobs");
        String currentDirectory = System.getProperty("user.dir");

        while (true) {
            reapCompletedJobs();
            System.out.print("$ ");

            String input = scanner.nextLine();
            List<String> parts = parseInput(input);

            if (parts.isEmpty()) continue;

            if (parts.contains("|")) {
                runPipeline(parts, currentDirectory);
                continue;
            }

            String command = parts.get(0);

            if (command.equals("exit")) {
                break;
            } else if (command.equals("echo")) {
                String[] outputFileHolder = new String[1];
                String[] errorFileHolder = new String[1];
                boolean[] appendOutputHolder = new boolean[1];

                removeRedirections(parts, outputFileHolder, errorFileHolder, appendOutputHolder);

                String output = String.join(" ", parts.subList(1, parts.size()));

                if (outputFileHolder[0] != null) {
                    try (FileOutputStream fos =
                            new FileOutputStream(outputFileHolder[0], appendOutputHolder[0])) {
                        fos.write((output + System.lineSeparator()).getBytes());
                    }
                } else {
                    System.out.println(output);
                }

                if (errorFileHolder[0] != null) {
                    try (FileOutputStream fos = new FileOutputStream(errorFileHolder[0], true)) {
                        // create/keep stderr file
                    }
                }
            } else if (command.equals("pwd")) {
                System.out.println(currentDirectory);
            } else if (command.equals("cd")) {
                String originalPath = parts.size() > 1 ? parts.get(1) : "";
                String path = originalPath;

                if (path.equals("~")) path = System.getenv("HOME");

                File dir = new File(path);
                if (!dir.isAbsolute()) dir = new File(currentDirectory, path);

                if (dir.exists() && dir.isDirectory()) {
                    currentDirectory = dir.getCanonicalPath();
                } else {
                    System.out.println("cd: " + originalPath + ": No such file or directory");
                }
            } else if (command.equals("jobs")) {
                printJobs();
            } else if (command.equals("type")) {
                String target = parts.get(1);

                if (builtins.contains(target)) {
                    System.out.println(target + " is a shell builtin");
                } else {
                    String path = findExecutable(target);
                    System.out.println(
                            path != null ? target + " is " + path : target + ": not found");
                }
            } else {
                runExternalCommand(parts, currentDirectory);
            }
        }
    }

    private static void printJobs() {
        List<Job> jobsToRemove = new ArrayList<>();

        int highestJobNumber = -1;
        int secondHighestJobNumber = -1;

        for (Job job : jobs) {
            if (job.jobNumber > highestJobNumber) {
                secondHighestJobNumber = highestJobNumber;
                highestJobNumber = job.jobNumber;
            } else if (job.jobNumber > secondHighestJobNumber) {
                secondHighestJobNumber = job.jobNumber;
            }
        }

        for (Job job : jobs) {
            char marker = getJobMarker(job.jobNumber, highestJobNumber, secondHighestJobNumber);

            if (job.process.isAlive()) {
                System.out.printf(
                        "[%d]%c  %-24s%s%n", job.jobNumber, marker, "Running", job.command);
            } else {
                String cmd = removeTrailingAmpersand(job.command);

                System.out.printf("[%d]%c  %-24s%s%n", job.jobNumber, marker, "Done", cmd);

                jobsToRemove.add(job);
            }
        }

        jobs.removeAll(jobsToRemove);
    }

    private static void reapCompletedJobs() {
        List<Job> jobsToRemove = new ArrayList<>();

        int highestJobNumber = -1;
        int secondHighestJobNumber = -1;

        for (Job job : jobs) {
            if (job.jobNumber > highestJobNumber) {
                secondHighestJobNumber = highestJobNumber;
                highestJobNumber = job.jobNumber;
            } else if (job.jobNumber > secondHighestJobNumber) {
                secondHighestJobNumber = job.jobNumber;
            }
        }

        for (Job job : jobs) {
            if (!job.process.isAlive()) {
                char marker = getJobMarker(job.jobNumber, highestJobNumber, secondHighestJobNumber);
                String cmd = removeTrailingAmpersand(job.command);

                System.out.printf("[%d]%c  %-24s%s%n", job.jobNumber, marker, "Done", cmd);

                jobsToRemove.add(job);
            }
        }

        jobs.removeAll(jobsToRemove);
    }

    private static String removeTrailingAmpersand(String command) {
        if (command.endsWith(" &")) {
            return command.substring(0, command.length() - 2);
        }

        return command;
    }

    private static char getJobMarker(
            int jobNumber, int highestJobNumber, int secondHighestJobNumber) {
        if (jobNumber == highestJobNumber) {
            return '+';
        }

        if (jobNumber == secondHighestJobNumber) {
            return '-';
        }

        return ' ';
    }

    private static void removeRedirections(
            List<String> parts,
            String[] outputFileHolder,
            String[] errorFileHolder,
            boolean[] appendOutputHolder) {
        List<String> cleaned = new ArrayList<>();

        for (int i = 0; i < parts.size(); i++) {
            String part = parts.get(i);

            if ((part.equals(">>") || part.equals("1>>")) && i + 1 < parts.size()) {
                outputFileHolder[0] = parts.get(i + 1);
                appendOutputHolder[0] = true;
                i++;
            } else if ((part.equals(">") || part.equals("1>")) && i + 1 < parts.size()) {
                outputFileHolder[0] = parts.get(i + 1);
                appendOutputHolder[0] = false;
                i++;
            } else if (part.equals("2>>") && i + 1 < parts.size()) {
                errorFileHolder[0] = parts.get(i + 1);
                i++;
            } else if (part.equals("2>") && i + 1 < parts.size()) {
                errorFileHolder[0] = parts.get(i + 1);
                i++;
            } else {
                cleaned.add(part);
            }
        }

        parts.clear();
        parts.addAll(cleaned);
    }

    private static List<String> parseInput(String input) {
        List<String> result = new ArrayList<>();
        StringBuilder current = new StringBuilder();

        boolean inSingleQuotes = false;
        boolean inDoubleQuotes = false;

        for (int i = 0; i < input.length(); i++) {
            char ch = input.charAt(i);

            if (ch == '\\') {
                if (inSingleQuotes) {
                    current.append(ch);
                } else if (inDoubleQuotes) {
                    if (i + 1 < input.length()) {
                        char next = input.charAt(i + 1);

                        if (next == '"' || next == '\\') {
                            current.append(next);
                            i++;
                        } else {
                            current.append(ch);
                        }
                    } else {
                        current.append(ch);
                    }
                } else {
                    if (i + 1 < input.length()) {
                        current.append(input.charAt(i + 1));
                        i++;
                    }
                }
            } else if (ch == '\'' && !inDoubleQuotes) {
                inSingleQuotes = !inSingleQuotes;
            } else if (ch == '"' && !inSingleQuotes) {
                inDoubleQuotes = !inDoubleQuotes;
            } else if (Character.isWhitespace(ch) && !inSingleQuotes && !inDoubleQuotes) {
                if (current.length() > 0) {
                    result.add(current.toString());
                    current.setLength(0);
                }
            } else {
                current.append(ch);
            }
        }

        if (current.length() > 0) result.add(current.toString());

        return result;
    }

    private static void runExternalCommand(List<String> parts, String currentDirectory)
            throws Exception {
        String outputFile = null;
        String errorFile = null;
        boolean appendOutput = false;
        boolean appendError = false;

        List<String> commandParts = new ArrayList<>();

        for (int i = 0; i < parts.size(); i++) {
            String part = parts.get(i);

            if ((part.equals(">>") || part.equals("1>>")) && i + 1 < parts.size()) {
                outputFile = parts.get(i + 1);
                appendOutput = true;
                i++;
            } else if ((part.equals(">") || part.equals("1>")) && i + 1 < parts.size()) {
                outputFile = parts.get(i + 1);
                appendOutput = false;
                i++;
            } else if (part.equals("2>>") && i + 1 < parts.size()) {
                errorFile = parts.get(i + 1);
                appendError = true;
                i++;
            } else if (part.equals("2>") && i + 1 < parts.size()) {
                errorFile = parts.get(i + 1);
                appendError = false;
                i++;
            } else {
                commandParts.add(part);
            }
        }

        boolean runInBackground = false;

        if (!commandParts.isEmpty() && commandParts.get(commandParts.size() - 1).equals("&")) {
            runInBackground = true;
            commandParts.remove(commandParts.size() - 1);
        }

        if (commandParts.isEmpty()) return;

        String originalCommand = String.join(" ", commandParts);
        if (runInBackground) {
            originalCommand += " &";
        }

        String command = commandParts.get(0);

        if (findExecutable(command) == null) {
            System.out.println(command + ": command not found");
            return;
        }

        ProcessBuilder processBuilder = new ProcessBuilder(commandParts);
        processBuilder.directory(new File(currentDirectory));

        if (outputFile != null) {
            processBuilder.redirectOutput(
                    appendOutput
                            ? ProcessBuilder.Redirect.appendTo(new File(outputFile))
                            : ProcessBuilder.Redirect.to(new File(outputFile)));
        } else {
            processBuilder.redirectOutput(ProcessBuilder.Redirect.INHERIT);
        }

        if (errorFile != null) {
            processBuilder.redirectError(
                    appendError
                            ? ProcessBuilder.Redirect.appendTo(new File(errorFile))
                            : ProcessBuilder.Redirect.to(new File(errorFile)));
        } else {
            processBuilder.redirectError(ProcessBuilder.Redirect.INHERIT);
        }

        Process process = processBuilder.start();

        if (runInBackground) {
            int jobNumber = getNextJobNumber();
            jobs.add(new Job(jobNumber, process.pid(), originalCommand, process));
            System.out.println("[" + jobNumber + "] " + process.pid());
        } else {
            process.waitFor();
        }
    }

    private static void runPipeline(List<String> parts, String currentDirectory) throws Exception {
        int pipeIndex = parts.indexOf("|");

        List<String> leftCommand = new ArrayList<>(parts.subList(0, pipeIndex));
        List<String> rightCommand = new ArrayList<>(parts.subList(pipeIndex + 1, parts.size()));

        if (leftCommand.isEmpty() || rightCommand.isEmpty()) {
            return;
        }

        // Special case: right side is builtin type.
        // Example: ls | type exit
        // The left output should not be printed.
        if (rightCommand.get(0).equals("type")) {
            ProcessBuilder leftBuilder = new ProcessBuilder(leftCommand);
            leftBuilder.directory(new File(currentDirectory));
            leftBuilder.redirectError(ProcessBuilder.Redirect.INHERIT);

            Process leftProcess = leftBuilder.start();

            if (rightCommand.size() > 1) {
                String target = rightCommand.get(1);
                Set<String> builtins = Set.of("echo", "exit", "type", "pwd", "cd", "jobs");

                if (builtins.contains(target)) {
                    System.out.println(target + " is a shell builtin");
                } else {
                    String path = findExecutable(target);
                    System.out.println(
                            path != null ? target + " is " + path : target + ": not found");
                }
            }

            leftProcess.destroyForcibly();
            leftProcess.waitFor();
            return;
        }

        // Special case: left side is builtin echo.
        // Example: echo apple-orange | wc
        if (leftCommand.get(0).equals("echo")) {
            String text =
                    String.join(" ", leftCommand.subList(1, leftCommand.size()))
                            + System.lineSeparator();

            ProcessBuilder rightBuilder = new ProcessBuilder(rightCommand);
            rightBuilder.directory(new File(currentDirectory));
            rightBuilder.redirectError(ProcessBuilder.Redirect.INHERIT);
            rightBuilder.redirectOutput(ProcessBuilder.Redirect.INHERIT);

            Process rightProcess = rightBuilder.start();

            rightProcess.getOutputStream().write(text.getBytes());
            rightProcess.getOutputStream().close();

            rightProcess.waitFor();
            return;
        }

        // Normal external | external pipeline
        ProcessBuilder leftBuilder = new ProcessBuilder(leftCommand);
        ProcessBuilder rightBuilder = new ProcessBuilder(rightCommand);

        leftBuilder.directory(new File(currentDirectory));
        rightBuilder.directory(new File(currentDirectory));

        leftBuilder.redirectError(ProcessBuilder.Redirect.INHERIT);
        rightBuilder.redirectError(ProcessBuilder.Redirect.INHERIT);
        rightBuilder.redirectOutput(ProcessBuilder.Redirect.INHERIT);

        List<Process> processes = ProcessBuilder.startPipeline(List.of(leftBuilder, rightBuilder));

        Process leftProcess = processes.get(0);
        Process rightProcess = processes.get(1);

        rightProcess.waitFor();

        if (leftProcess.isAlive()) {
            leftProcess.destroyForcibly();
            leftProcess.waitFor();
        }
    }

    private static String findExecutable(String command) {
        String pathEnv = System.getenv("PATH");
        if (pathEnv == null) return null;

        String[] directories = pathEnv.split(File.pathSeparator);

        for (String directory : directories) {
            File file = new File(directory, command);

            if (file.exists() && file.isFile() && file.canExecute()) {
                return file.getAbsolutePath();
            }
        }

        return null;
    }

    private static int getNextJobNumber() {
        int number = 1;

        while (true) {
            boolean used = false;

            for (Job job : jobs) {
                if (job.jobNumber == number) {
                    used = true;
                    break;
                }
            }

            if (!used) {
                return number;
            }

            number++;
        }
    }
}