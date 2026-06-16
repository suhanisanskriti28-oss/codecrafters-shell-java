import java.util.Scanner;

public class Main {
    public static void main(String[] args) throws Exception {
        Scanner sc = new Scanner(System.in);

        while (true) {
            System.out.print("$ ");
            String input = sc.nextLine(),
                    fw = input.indexOf(" ") == -1 ? input : input.substring(0, input.indexOf(" ")),
                    rem = input.indexOf(" ") == -1 ? "" : input.substring(input.indexOf(' ') + 1);
            if (fw.equals("exit")) System.exit(0);
            else if (fw.equals("type")) {
                if (rem.equals("exit") || rem.equals("echo") || rem.equals("type"))
                    System.out.println(rem + " is a shell builtin");
                else System.out.println(rem + ": not found");
            } else if (fw.equals("echo")) {
                System.out.println(rem);
            } else System.out.println(fw + ": command not found");
        }
    }
}