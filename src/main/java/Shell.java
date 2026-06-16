import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public class Shell {
    private static final Set<String> BUILTINS = Set.of("echo", "exit", "type", "pwd", "cd");

    private Path currentDirectory = Paths.get("").toAbsolutePath();

    public void run(String line) throws IOException, InterruptedException {
        List<String> args = Parser.parse(line);
        if (args.isEmpty()) {
            return;
        }

        String command = args.get(0);

        switch (command) {
            case "exit" -> {
                int status = 0;
                if (args.size() > 1) {
                    status = Integer.parseInt(args.get(1));
                }
                System.exit(status);
            }
            case "echo" -> System.out.println(String.join(" ", args.subList(1, args.size())));
            case "type" -> handleType(args);
            case "pwd" -> System.out.println(currentDirectory.toAbsolutePath());
            case "cd" -> handleCd(args);
            default -> {
                if (resolveCommand(command).isPresent()) {
                    runExternal(args);
                } else {
                    System.err.println(command + ": command not found");
                }
            }
        }
    }

    private void handleType(List<String> args) {
        String name = args.get(1);
        if (BUILTINS.contains(name)) {
            System.out.println(name + " is a shell builtin");
            return;
        }

        Optional<Path> executable = resolveCommand(name);
        if (executable.isPresent()) {
            System.out.println(name + " is " + executable.get().toAbsolutePath());
        } else {
            System.err.println(name + ": not found");
        }
    }

    private Optional<Path> resolveCommand(String command) {
        Path direct = Paths.get(command);
        if (direct.isAbsolute() && Files.isExecutable(direct)) {
            return Optional.of(direct);
        }
        return findExecutable(command);
    }

    private void handleCd(List<String> args) throws IOException {
        String target;
        if (args.size() < 2) {
            target = System.getenv("HOME");
        } else {
            target = args.get(1);
            if (target.startsWith("~")) {
                target = System.getenv("HOME") + target.substring(1);
            }
        }

        Path next = currentDirectory.resolve(target).normalize();
        if (Files.isDirectory(next)) {
            currentDirectory = next.toRealPath();
        } else {
            System.err.println("cd: " + target + ": No such file or directory");
        }
    }

    private Optional<Path> findExecutable(String command) {
        String pathEnv = System.getenv("PATH");
        if (pathEnv == null) {
            return Optional.empty();
        }

        return Arrays.stream(pathEnv.split(":"))
                .map(Paths::get)
                .map(dir -> dir.resolve(command))
                .filter(Files::exists)
                .filter(Files::isExecutable)
                .findFirst();
    }

    private void runExternal(List<String> args) throws IOException, InterruptedException {
        ProcessBuilder builder = new ProcessBuilder(args);
        builder.directory(currentDirectory.toFile());
        builder.inheritIO();
        builder.start().waitFor();
    }
}
