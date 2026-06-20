import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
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
            Redirect redirect = parseRedirect(parts);

            if (parts.isEmpty()) {
                continue;
            } else if (parts.get(0).equals("exit")) {
                break;
            } else if (parts.get(0).equals("echo")) {
                writeOutput(String.join(" ", redirect.arguments.subList(1, redirect.arguments.size())) + "\n", redirect);
            } else if (parts.get(0).equals("pwd")) {
                writeOutput(currentDirectory.getAbsolutePath() + "\n", redirect);
            } else if (parts.get(0).equals("cd")) {
                String directory = redirect.arguments.size() > 1 ? redirect.arguments.get(1) : "";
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
                String command = redirect.arguments.size() > 1 ? redirect.arguments.get(1) : "";

                if (builtins.contains(command)) {
                    writeOutput(command + " is a shell builtin\n", redirect);
                } else {
                    String path = System.getenv("PATH");
                    boolean found = false;

                    for (String dir : path.split(":")) {
                        File file = new File(dir, command);

                        if (file.exists() && file.canExecute()) {
                            writeOutput(command + " is " + file.getAbsolutePath() + "\n", redirect);
                            found = true;
                            break;
                        }
                    }

                    if (!found) {
                        writeOutput(command + ": not found\n", redirect);
                    }
                }
            } else {
                String command = parts.get(0);

                String path = System.getenv("PATH");
                boolean found = false;

                for (String dir : path.split(":")) {
                    File file = new File(dir, command);

                    if (file.exists() && file.canExecute()) {
                        ProcessBuilder pb = new ProcessBuilder(redirect.arguments);
                        pb.directory(currentDirectory);
                        pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                        pb.redirectOutput(ProcessBuilder.Redirect.PIPE);
                        Process process = pb.start();
                        String output;
                        try (InputStream inputStream = process.getInputStream()) {
                            output = new String(inputStream.readAllBytes(), StandardCharsets.UTF_8);
                        }
                        process.waitFor();
                        writeOutput(output, redirect);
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
            } else if (!inSingleQuotes && ch == '\\') {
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

    private static Redirect parseRedirect(List<String> parts) {
        List<String> arguments = new ArrayList<>();
        File outputFile = null;

        for (int i = 0; i < parts.size(); i++) {
            String part = parts.get(i);

            if ((part.equals(">") || part.equals("1>")) && i + 1 < parts.size()) {
                outputFile = new File(parts.get(i + 1));
                i++;
            } else {
                arguments.add(part);
            }
        }

        return new Redirect(arguments, outputFile);
    }

    private static void writeOutput(String output, Redirect redirect) throws IOException {
        if (redirect.outputFile == null) {
            System.out.print(output);
        } else {
            try (FileWriter writer = new FileWriter(redirect.outputFile)) {
                writer.write(output);
            }
        }
    }

    private static class Redirect {
        private final List<String> arguments;
        private final File outputFile;

        private Redirect(List<String> arguments, File outputFile) {
            this.arguments = arguments;
            this.outputFile = outputFile;
        }
    }
}
