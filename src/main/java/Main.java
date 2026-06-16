import java.io.File;
import java.util.Scanner;

public class Main {
    public static void main(String[] args) throws Exception {

        Scanner sc = new Scanner(System.in);

        while (true) {
            System.out.print("$ ");
            String s1 = sc.nextLine();

            if (s1.equals("exit") || s1.equals("exit 0")) {
                return;
            } else if (s1.contains(" > ")
                    || s1.contains(" 1> ")
                    || s1.contains(" 2> ")
                    || s1.contains(" >> ")
                    || s1.contains(" 1>> ")
                    || s1.contains(" 2>> ")) {

                String operator;
                boolean redirectError = false;
                boolean append = false;

                if (s1.contains(" 2>> ")) {
                    operator = " 2>> ";
                    redirectError = true;
                    append = true;
                } else if (s1.contains(" 1>> ")) {
                    operator = " 1>> ";
                    append = true;
                } else if (s1.contains(" >> ")) {
                    operator = " >> ";
                    append = true;
                } else if (s1.contains(" 2> ")) {
                    operator = " 2> ";
                    redirectError = true;
                } else if (s1.contains(" 1> ")) {
                    operator = " 1> ";
                } else {
                    operator = " > ";
                }

                String[] redirParts = s1.split(java.util.regex.Pattern.quote(operator), 2);

                String commandPart = redirParts[0];
                String fileName = parseCommand(redirParts[1])[0];

                File outputFile =
                        fileName.startsWith("/")
                                ? new File(fileName)
                                : new File(System.getProperty("user.dir"), fileName);

                String[] parts = parseCommand(commandPart);

                if (parts[0].equals("echo")) {
                    StringBuilder output = new StringBuilder();

                    for (int i = 1; i < parts.length; i++) {
                        if (i > 1) output.append(" ");
                        output.append(parts[i]);
                    }

                    if (redirectError) {
                        System.out.println(output);

                        if (append) {
                            java.nio.file.Files.writeString(
                                    outputFile.toPath(),
                                    "",
                                    java.nio.file.StandardOpenOption.CREATE,
                                    java.nio.file.StandardOpenOption.APPEND);
                        } else {
                            java.nio.file.Files.writeString(outputFile.toPath(), "");
                        }
                    } else if (append) {
                        java.nio.file.Files.writeString(
                                outputFile.toPath(),
                                output + "\n",
                                java.nio.file.StandardOpenOption.CREATE,
                                java.nio.file.StandardOpenOption.APPEND);
                    } else {
                        java.nio.file.Files.writeString(outputFile.toPath(), output + "\n");
                    }

                    continue;
                }

                String command = parts[0];
                String path = System.getenv("PATH");
                String[] dirs = path.split(File.pathSeparator);

                boolean executed = false;

                for (String dir : dirs) {
                    File file = new File(dir, command);

                    if (file.exists() && file.isFile() && file.canExecute()) {
                        ProcessBuilder pb = new ProcessBuilder(parts);
                        pb.directory(new File(System.getProperty("user.dir")));

                        if (redirectError) {
                            if (append) {
                                pb.redirectError(ProcessBuilder.Redirect.appendTo(outputFile));
                            } else {
                                pb.redirectError(outputFile);
                            }
                            pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);
                        } else {
                            if (append) {
                                pb.redirectOutput(ProcessBuilder.Redirect.appendTo(outputFile));
                            } else {
                                pb.redirectOutput(outputFile);
                            }
                            pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                        }

                        Process process = pb.start();
                        process.waitFor();

                        executed = true;
                        break;
                    }
                }

                if (!executed) {
                    System.out.println(command + ": command not found");
                }

                continue;
            } else if (s1.startsWith("echo ")) {
                String[] parts = parseCommand(s1);

                for (int i = 1; i < parts.length; i++) {
                    if (i > 1) System.out.print(" ");
                    System.out.print(parts[i]);
                }

                System.out.println();
                continue;
            } else if (s1.startsWith("type ")) {
                String output = s1.substring(5);

                if (output.equals("echo")
                        || output.equals("exit")
                        || output.equals("type")
                        || output.equals("pwd")
                        || output.equals("cd")
                        || output.equals("jobs")) {
                    System.out.println(output + " is a shell builtin");
                    continue;
                }

                String path = System.getenv("PATH");
                String[] dirs = path.split(File.pathSeparator);

                boolean found = false;

                for (String dir : dirs) {
                    File file = new File(dir, output);

                    if (file.exists() && file.isFile() && file.canExecute()) {
                        System.out.println(output + " is " + file.getAbsolutePath());
                        found = true;
                        break;
                    }
                }

                if (!found) {
                    System.out.println(output + ": not found");
                }

                continue;
            } else if (s1.equals("pwd")) {
                System.out.println(System.getProperty("user.dir"));
                continue;
            } else if (s1.startsWith("cd ")) {
                String path = s1.substring(3);
                File dir;

                if (path.equals("~")) {
                    dir = new File(System.getenv("HOME"));
                } else if (path.startsWith("/")) {
                    dir = new File(path);
                } else {
                    dir = new File(System.getProperty("user.dir"), path);
                }

                if (dir.exists() && dir.isDirectory()) {
                    System.setProperty("user.dir", dir.getCanonicalPath());
                } else {
                    System.out.println("cd: " + path + ": No such file or directory");
                }

                continue;
            } else if (s1.equals("jobs")) {
                continue;
            } else {
                String[] parts = parseCommand(s1);
                String command = parts[0];

                String path = System.getenv("PATH");
                String[] dirs = path.split(File.pathSeparator);

                boolean executed = false;

                for (String dir : dirs) {
                    File file = new File(dir, command);

                    if (file.exists() && file.isFile() && file.canExecute()) {
                        ProcessBuilder pb = new ProcessBuilder(parts);
                        pb.directory(new File(System.getProperty("user.dir")));
                        pb.inheritIO();

                        Process process = pb.start();
                        process.waitFor();

                        executed = true;
                        break;
                    }
                }

                if (executed) {
                    continue;
                }

                System.out.println(s1 + ": command not found");
            }
        }
    }

    public static String[] parseCommand(String input) {
        java.util.List<String> args = new java.util.ArrayList<>();
        StringBuilder current = new StringBuilder();

        boolean inSingleQuote = false;
        boolean inDoubleQuote = false;

        for (int i = 0; i < input.length(); i++) {
            char ch = input.charAt(i);

            if (ch == '\\' && !inSingleQuote) {
                if (i + 1 < input.length()) {
                    current.append(input.charAt(i + 1));
                    i++;
                }
            } else if (ch == '\'' && !inDoubleQuote) {
                inSingleQuote = !inSingleQuote;
            } else if (ch == '"' && !inSingleQuote) {
                inDoubleQuote = !inDoubleQuote;
            } else if (ch == ' ' && !inSingleQuote && !inDoubleQuote) {
                if (current.length() > 0) {
                    args.add(current.toString());
                    current.setLength(0);
                }
            } else {
                current.append(ch);
            }
        }

        if (current.length() > 0) {
            args.add(current.toString());
        }

        return args.toArray(new String[0]);
    }
}
