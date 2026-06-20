import java.io.File;
import java.util.Scanner;
import java.util.Set;

public class Main {
    public static void main(String[] args) throws Exception {
        Scanner scanner = new Scanner(System.in);
        File currentDirectory = new File(System.getProperty("user.dir"));

        Set<String> builtins = Set.of("echo", "exit", "type", "pwd", "cd");

        while (true) {
            System.out.print("$ ");
            String input = scanner.nextLine();

            if (input.equals("exit")) {
                break;
            } else if (input.startsWith("echo ")) {
                System.out.println(input.substring(5));
            } else if (input.equals("pwd")) {
                System.out.println(currentDirectory.getAbsolutePath());
            } else if (input.startsWith("cd ")) {
                String directory = input.substring(3);
                if (directory.equals("~")) {
                    directory = System.getenv("HOME");
                }
                File targetDirectory = new File(directory);

                if (!targetDirectory.isAbsolute()) {
                    targetDirectory = new File(currentDirectory, directory);
                }

                targetDirectory = targetDirectory.getCanonicalFile();

                if (targetDirectory.isDirectory()) {
                    currentDirectory = targetDirectory;
                } else {
                    System.out.println("cd: " + directory + ": No such file or directory");
                }
            } else if (input.startsWith("type ")) {
                String command = input.substring(5);

                if (builtins.contains(command)) {
                    System.out.println(command + " is a shell builtin");
                } else {
                    String path = System.getenv("PATH");
                    boolean found = false;

                    for (String dir : path.split(":")) {
                        File file = new File(dir, command);

                        if (file.exists() && file.canExecute()) {
                            System.out.println(command + " is " + file.getAbsolutePath());
                            found = true;
                            break;
                        }
                    }

                    if (!found) {
                        System.out.println(command + ": not found");
                    }
                }
            } else {
                String[] parts = input.split("\\s+");
                String command = parts[0];

                String path = System.getenv("PATH");
                boolean found = false;

                for (String dir : path.split(":")) {
                    File file = new File(dir, command);

                    if (file.exists() && file.canExecute()) {
                        ProcessBuilder pb = new ProcessBuilder(parts);
                        pb.directory(currentDirectory);
                        pb.inheritIO();
                        Process process = pb.start();
                        process.waitFor();
                        found = true;
                        break;
                    }
                }

                if (!found) {
                    System.out.println(command + ": command not found");
                }
            }
        }

        scanner.close();
    }
}
