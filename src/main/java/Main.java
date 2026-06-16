import java.io.*;
import java.util.*;

public class Main {

    private static File findExecutable(String cmd) {
        String path = System.getenv("PATH");

        if (path == null) {
            return null;
        }

        String[] dirs = path.split(":");

        for (String dir : dirs) {
            File file = new File(dir, cmd);

            if (file.exists() && file.canExecute()) {
                return file;
            }
        }

        return null;
    }

    public static void main(String[] args) throws Exception {
        Scanner sc = new Scanner(System.in);

        String currentDir = System.getProperty("user.dir");

        while (true) {
            System.out.print("$ ");
            String input = sc.nextLine();

            if (input.isEmpty()) {
                continue;
            }

            String[] parts = input.split(" ");

            // exit
            if (input.equals("exit")) {
                break;
            }

            // echo
            else if (parts[0].equals("echo")) {
                if (parts.length > 1) {
                    System.out.println(input.substring(5));
                } else {
                    System.out.println();
                }
            }

            // pwd
            else if (parts[0].equals("pwd")) {
                System.out.println(currentDir);
            }

            // cd
            else if (parts[0].equals("cd")) {

                if (parts.length < 2) {
                    continue;
                }

                File dir;

                if (parts[1].startsWith("/")) {
                    // Absolute path
                    dir = new File(parts[1]);
                } else {
                    // Relative path
                    dir = new File(currentDir, parts[1]);
                }

                if (dir.exists() && dir.isDirectory()) {
                    currentDir = dir.getCanonicalPath();
                } else {
                    System.out.println("cd: " + parts[1] + ": No such file or directory");
                }
            }

            // type
            else if (parts[0].equals("type")) {

                if (parts.length < 2) {
                    continue;
                }

                String cmd = parts[1];

                if (cmd.equals("echo")
                        || cmd.equals("exit")
                        || cmd.equals("type")
                        || cmd.equals("pwd")
                        || cmd.equals("cd")) {

                    System.out.println(cmd + " is a shell builtin");
                } else {

                    File executable = findExecutable(cmd);

                    if (executable != null) {
                        System.out.println(cmd + " is " + executable.getAbsolutePath());
                    } else {
                        System.out.println(cmd + ": not found");
                    }
                }
            }

            // external commands
            else {

                File executable = findExecutable(parts[0]);

                if (executable == null) {
                    System.out.println(parts[0] + ": command not found");
                    continue;
                }

                ProcessBuilder pb = new ProcessBuilder(parts);
                pb.directory(new File(currentDir));
                pb.inheritIO();

                Process process = pb.start();
                process.waitFor();
            }
        }

        sc.close();
    }
}
