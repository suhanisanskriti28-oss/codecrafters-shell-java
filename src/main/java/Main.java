import java.io.*;
import java.util.*;

public class Main {
    static String redirectOutFile = null;
    static String redirectErrFile = null;
    static boolean appendOut = false;
    static boolean appendErr = false;

    public static void main(String[] args) throws Exception {
        BufferedReader reader = new BufferedReader(new InputStreamReader(System.in));

        while (true) {
            System.out.print("$ ");
            System.out.flush();

            String input = reader.readLine();
            if (input == null) break;
            input = input.trim();
            if (input.isEmpty()) continue;

            List<String> tokens = parseInput(input);
            if (tokens.isEmpty()) continue;

            redirectOutFile = null;
            redirectErrFile = null;
            appendOut = false;
            appendErr = false;

            List<String> cmdTokens = extractRedirections(tokens);
            if (cmdTokens.isEmpty()) continue;

            String command = cmdTokens.get(0);
            PrintStream originalOut = System.out;
            PrintStream originalErr = System.err;

            if (redirectOutFile != null) {
                FileOutputStream fos = new FileOutputStream(redirectOutFile, appendOut);
                System.setOut(new PrintStream(fos));
            }
            if (redirectErrFile != null) {
                FileOutputStream fos = new FileOutputStream(redirectErrFile, appendErr);
                System.setErr(new PrintStream(fos));
            }

            try {
                if (command.equals("exit")) {
                    int code = cmdTokens.size() > 1 ? Integer.parseInt(cmdTokens.get(1)) : 0;
                    System.exit(code);
                } else if (command.equals("echo")) {
                    System.out.println(String.join(" ", cmdTokens.subList(1, cmdTokens.size())));
                } else if (command.equals("pwd")) {
                    System.out.println(System.getProperty("user.dir"));
                } else if (command.equals("cd")) {
                    String dir = cmdTokens.size() > 1 ? cmdTokens.get(1) : "~";
                    if (dir.equals("~")) {
                        dir = System.getenv("HOME");
                        if (dir == null) dir = System.getProperty("user.home");
                    }
                    File newDir = new File(dir);
                    if (!newDir.isAbsolute())
                        newDir = new File(System.getProperty("user.dir"), dir);
                    if (newDir.exists() && newDir.isDirectory()) {
                        System.setProperty("user.dir", newDir.getCanonicalPath());
                    } else {
                        System.err.println(
                                "cd: " + cmdTokens.get(1) + ": No such file or directory");
                    }
                } else if (command.equals("type")) {
                    handleType(cmdTokens);
                } else {
                    runExternalProgram(cmdTokens);
                }
            } finally {
                System.out.flush();
                System.err.flush();
                System.setOut(originalOut);
                System.setErr(originalErr);
            }
        }
    }

    static List<String> extractRedirections(List<String> tokens) {
        List<String> cmd = new ArrayList<>();
        for (int i = 0; i < tokens.size(); i++) {
            String t = tokens.get(i);
            if ((t.equals(">") || t.equals("1>")) && i + 1 < tokens.size()) {
                redirectOutFile = tokens.get(++i);
                appendOut = false;
            } else if ((t.equals(">>") || t.equals("1>>")) && i + 1 < tokens.size()) {
                redirectOutFile = tokens.get(++i);
                appendOut = true;
            } else if (t.equals("2>") && i + 1 < tokens.size()) {
                redirectErrFile = tokens.get(++i);
                appendErr = false;
            } else if (t.equals("2>>") && i + 1 < tokens.size()) {
                redirectErrFile = tokens.get(++i);
                appendErr = true;
            } else {
                cmd.add(t);
            }
        }
        return cmd;
    }

    static void runExternalProgram(List<String> tokens) throws Exception {
        String command = tokens.get(0);
        String execPath = findExecutable(command);

        if (execPath == null) {
            System.err.println(command + ": command not found");
            return;
        }

        List<String> shellCmd = new ArrayList<>();
        shellCmd.add("/bin/sh");
        shellCmd.add("-c");

        StringBuilder sb = new StringBuilder("exec -a ");
        sb.append(shellEscape(command));
        sb.append(" ");
        sb.append(shellEscape(execPath));
        for (int i = 1; i < tokens.size(); i++) {
            sb.append(" ").append(shellEscape(tokens.get(i)));
        }
        shellCmd.add(sb.toString());

        ProcessBuilder pb = new ProcessBuilder(shellCmd);
        pb.directory(new File(System.getProperty("user.dir")));

        if (redirectOutFile != null) {
            pb.redirectOutput(
                    appendOut
                            ? ProcessBuilder.Redirect.appendTo(new File(redirectOutFile))
                            : ProcessBuilder.Redirect.to(new File(redirectOutFile)));
        } else {
            pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
        }
        if (redirectErrFile != null) {
            pb.redirectError(
                    appendErr
                            ? ProcessBuilder.Redirect.appendTo(new File(redirectErrFile))
                            : ProcessBuilder.Redirect.to(new File(redirectErrFile)));
        } else {
            pb.redirectError(ProcessBuilder.Redirect.INHERIT);
        }

        Process process = pb.start();
        process.waitFor();
    }

    static String shellEscape(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }

    static String findExecutable(String command) {
        File direct = new File(command);
        if (direct.isAbsolute() && direct.canExecute()) return command;

        String path = System.getenv("PATH");
        if (path == null) return null;
        for (String dir : path.split(":")) {
            File f = new File(dir, command);
            if (f.canExecute()) return f.getAbsolutePath();
        }
        return null;
    }

    static void handleType(List<String> tokens) {
        if (tokens.size() < 2) return;
        String cmd = tokens.get(1);
        Set<String> builtins = new HashSet<>(Arrays.asList("echo", "exit", "type", "pwd", "cd"));
        if (builtins.contains(cmd)) {
            System.out.println(cmd + " is a shell builtin");
        } else {
            String path = findExecutable(cmd);
            if (path != null) System.out.println(cmd + " is " + path);
            else System.out.println(cmd + ": not found");
        }
    }

    static List<String> parseInput(String input) {
        List<String> tokens = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inSingle = false, inDouble = false;
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            if (c == '\'' && !inDouble) {
                inSingle = !inSingle;
            } else if (c == '"' && !inSingle) {
                inDouble = !inDouble;
            } else if (c == '\\' && !inSingle) {
                if (i + 1 < input.length()) current.append(input.charAt(++i));
            } else if (c == ' ' && !inSingle && !inDouble) {
                if (current.length() > 0) {
                    tokens.add(current.toString());
                    current.setLength(0);
                }
            } else {
                current.append(c);
            }
        }
        if (current.length() > 0) tokens.add(current.toString());
        return tokens;
    }
}
