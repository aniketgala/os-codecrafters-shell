import java.io.File;
import java.util.ArrayList;
import java.util.List;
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
            List<String> parts = parseArguments(input);

            if (parts.isEmpty()) {
                continue;
            } else if (parts.get(0).equals("exit")) {
                break;
            } else if (parts.get(0).equals("echo")) {
                System.out.println(String.join(" ", parts.subList(1, parts.size())));
            } else if (parts.get(0).equals("pwd")) {
                System.out.println(currentDirectory.getAbsolutePath());
            } else if (parts.get(0).equals("cd")) {
                String directory = parts.size() > 1 ? parts.get(1) : "";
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
            } else if (parts.get(0).equals("type")) {
                String command = parts.size() > 1 ? parts.get(1) : "";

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
                String command = parts.get(0);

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

    private static List<String> parseArguments(String input) {
        List<String> parts = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inSingleQuotes = false;
        boolean inDoubleQuotes = false;
        boolean escaping = false;

        for (int i = 0; i < input.length(); i++) {
            char ch = input.charAt(i);

            if (escaping) {
                current.append(ch);
                escaping = false;
            } else if (!inSingleQuotes && !inDoubleQuotes && ch == '\\') {
                escaping = true;
            } else if (ch == '\'' && !inDoubleQuotes) {
                inSingleQuotes = !inSingleQuotes;
            } else if (ch == '"' && !inSingleQuotes) {
                inDoubleQuotes = !inDoubleQuotes;
            } else if (!inSingleQuotes && !inDoubleQuotes && Character.isWhitespace(ch)) {
                if (current.length() > 0) {
                    parts.add(current.toString());
                    current.setLength(0);
                }
            } else {
                current.append(ch);
            }
        }

        if (current.length() > 0) {
            parts.add(current.toString());
        }

        return parts;
    }
}
