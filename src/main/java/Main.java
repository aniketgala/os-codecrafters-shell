import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Scanner;
import java.util.Set;

public class Main {
    public static void main(String[] args) throws Exception {
        Scanner scanner = new Scanner(System.in);
        File currentDirectory = new File(System.getProperty("user.dir"));
        LinkedHashMap<Integer, BackgroundJob> backgroundJobs = new LinkedHashMap<>();

        Set<String> builtins = Set.of("echo", "exit", "type", "pwd", "cd", "jobs");

        while (true) {
            System.out.print("$ ");
            String input = scanner.nextLine();
            if (input.contains("|")) {
                String[] pipelineParts = input.split("\\|", 2);
                List<String> leftParts = parseArguments(pipelineParts[0].trim());
                List<String> rightParts = parseArguments(pipelineParts[1].trim());
                runPipeline(leftParts, rightParts, currentDirectory);
                reportCompletedJobs(backgroundJobs);
                continue;
            }
            List<String> parts = parseArguments(input);
            String commandName = parts.isEmpty() ? "" : parts.get(0);
            boolean background = !parts.isEmpty() && parts.get(parts.size() - 1).equals("&");
            if (background) {
                parts = new ArrayList<>(parts.subList(0, parts.size() - 1));
            }

            Redirect redirect = parseRedirect(parts);

            if (redirect.outputFile != null && !redirect.appendOutput) {
                touchFile(redirect.outputFile, false);
            }
            if (redirect.errorFile != null && !redirect.appendError) {
                touchFile(redirect.errorFile, false);
            }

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
                    writeError("cd: " + directory + ": No such file or directory\n", redirect);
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
                        writeError(command + ": not found\n", redirect);
                    }
                }
            } else if (parts.get(0).equals("jobs")) {
                List<Integer> completedJobs = new ArrayList<>();
                int lastJobNumber = -1;
                int previousJobNumber = -1;

                for (Map.Entry<Integer, BackgroundJob> entry : backgroundJobs.entrySet()) {
                    previousJobNumber = lastJobNumber;
                    lastJobNumber = entry.getKey();
                }

                for (Map.Entry<Integer, BackgroundJob> entry : backgroundJobs.entrySet()) {
                    int jobNumber = entry.getKey();
                    BackgroundJob job = entry.getValue();
                    String marker = jobNumber == lastJobNumber ? "+" : jobNumber == previousJobNumber ? "-" : " ";

                    if (job.process.isAlive()) {
                        System.out.println("[" + jobNumber + "]" + marker + "  " + String.format("%-24s", "Running") + job.command + " &");
                    } else if (!job.doneReported) {
                        System.out.println("[" + jobNumber + "]" + marker + "  " + String.format("%-24s", "Done") + job.command);
                        job.doneReported = true;
                        completedJobs.add(jobNumber);
                    }
                }

                for (int jobNumber : completedJobs) {
                    backgroundJobs.remove(jobNumber);
                }
            } else {
                String command = parts.get(0);

                String path = System.getenv("PATH");
                boolean found = false;
                int jobNumber = nextAvailableJobNumber(backgroundJobs);

                for (String dir : path.split(":")) {
                    File file = new File(dir, command);

                    if (file.exists() && file.canExecute()) {
                        ProcessBuilder pb = new ProcessBuilder(redirect.arguments);
                        pb.directory(currentDirectory);
                        if (background) {
                            pb.inheritIO();
                        } else {
                            pb.redirectOutput(ProcessBuilder.Redirect.PIPE);
                            if (redirect.errorFile == null) {
                                pb.redirectError(ProcessBuilder.Redirect.INHERIT);
                            } else {
                                pb.redirectError(ProcessBuilder.Redirect.PIPE);
                            }
                        }
                        Process process = pb.start();
                        if (background) {
                            System.out.println("[" + jobNumber + "] " + process.pid());
                            backgroundJobs.put(jobNumber, new BackgroundJob(String.join(" ", redirect.arguments), process));
                            found = true;
                            break;
                        }
                        String output;
                        String errorOutput = "";
                        try (InputStream inputStream = process.getInputStream()) {
                            output = new String(inputStream.readAllBytes(), StandardCharsets.UTF_8);
                        }
                        if (redirect.errorFile != null) {
                            try (InputStream errorStream = process.getErrorStream()) {
                                errorOutput = new String(errorStream.readAllBytes(), StandardCharsets.UTF_8);
                            }
                        }
                        process.waitFor();
                        writeOutput(output, redirect);
                        if (redirect.errorFile != null) {
                            writeError(errorOutput, redirect);
                        }
                        found = true;
                        break;
                    }
                }

                if (!found) {
                    writeError(command + ": command not found\n", redirect);
                }
            }

            if (!commandName.equals("jobs")) {
                reportCompletedJobs(backgroundJobs);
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
        File errorFile = null;
        boolean appendOutput = false;
        boolean appendError = false;

        for (int i = 0; i < parts.size(); i++) {
            String part = parts.get(i);

            if ((part.equals(">") || part.equals("1>") || part.equals(">>") || part.equals("1>>")) && i + 1 < parts.size()) {
                outputFile = new File(parts.get(i + 1));
                appendOutput = part.equals(">>") || part.equals("1>>");
                i++;
            } else if ((part.equals("2>") || part.equals("2>>")) && i + 1 < parts.size()) {
                errorFile = new File(parts.get(i + 1));
                appendError = part.equals("2>>");
                i++;
            } else {
                arguments.add(part);
            }
        }

        return new Redirect(arguments, outputFile, errorFile, appendOutput, appendError);
    }

    private static void writeOutput(String output, Redirect redirect) throws IOException {
        if (redirect.outputFile == null) {
            System.out.print(output);
        } else {
            try (FileWriter writer = new FileWriter(redirect.outputFile, redirect.appendOutput)) {
                writer.write(output);
            }
        }
    }

    private static void writeError(String output, Redirect redirect) throws IOException {
        if (redirect.errorFile == null) {
            System.err.print(output);
        } else {
            try (FileWriter writer = new FileWriter(redirect.errorFile, redirect.appendError)) {
                writer.write(output);
            }
        }
    }

    private static void touchFile(File file, boolean append) throws IOException {
        try (FileWriter writer = new FileWriter(file, append)) {
            // Truncate or create the redirected file up front.
        }
    }

    private static int nextAvailableJobNumber(LinkedHashMap<Integer, BackgroundJob> backgroundJobs) {
        int jobNumber = 1;
        while (backgroundJobs.containsKey(jobNumber)) {
            jobNumber++;
        }
        return jobNumber;
    }

    private static void reportCompletedJobs(LinkedHashMap<Integer, BackgroundJob> backgroundJobs) {
        List<Integer> completedJobs = new ArrayList<>();
        int lastJobNumber = -1;
        int previousJobNumber = -1;

        for (Map.Entry<Integer, BackgroundJob> entry : backgroundJobs.entrySet()) {
            previousJobNumber = lastJobNumber;
            lastJobNumber = entry.getKey();
        }

        for (Map.Entry<Integer, BackgroundJob> entry : backgroundJobs.entrySet()) {
            int jobNumber = entry.getKey();
            BackgroundJob job = entry.getValue();

            if (!job.process.isAlive() && !job.doneReported) {
                String marker = jobNumber == lastJobNumber ? "+" : jobNumber == previousJobNumber ? "-" : " ";
                System.out.println("[" + jobNumber + "]" + marker + "  " + String.format("%-24s", "Done") + job.command);
                job.doneReported = true;
                completedJobs.add(jobNumber);
            }
        }

        for (int jobNumber : completedJobs) {
            backgroundJobs.remove(jobNumber);
        }
    }

    private static void runPipeline(List<String> leftParts, List<String> rightParts, File currentDirectory) throws IOException, InterruptedException {
        ProcessBuilder leftBuilder = new ProcessBuilder(leftParts);
        ProcessBuilder rightBuilder = new ProcessBuilder(rightParts);

        leftBuilder.directory(currentDirectory);
        rightBuilder.directory(currentDirectory);
        leftBuilder.redirectError(ProcessBuilder.Redirect.INHERIT);
        rightBuilder.redirectError(ProcessBuilder.Redirect.INHERIT);
        leftBuilder.redirectOutput(ProcessBuilder.Redirect.PIPE);
        rightBuilder.redirectInput(ProcessBuilder.Redirect.PIPE);
        rightBuilder.redirectOutput(ProcessBuilder.Redirect.INHERIT);

        Process leftProcess = leftBuilder.start();
        Process rightProcess = rightBuilder.start();

        Thread pipeThread = new Thread(() -> {
            try (InputStream leftOutput = leftProcess.getInputStream();
                 java.io.OutputStream rightInput = rightProcess.getOutputStream()) {
                leftOutput.transferTo(rightInput);
            } catch (IOException ignored) {
                // The downstream command may exit early and close the pipe.
            }
        });
        pipeThread.start();

        rightProcess.waitFor();
        leftProcess.destroy();
        pipeThread.join();
        leftProcess.waitFor();
    }

    private static class Redirect {
        private final List<String> arguments;
        private final File outputFile;
        private final File errorFile;
        private final boolean appendOutput;
        private final boolean appendError;

        private Redirect(List<String> arguments, File outputFile, File errorFile, boolean appendOutput, boolean appendError) {
            this.arguments = arguments;
            this.outputFile = outputFile;
            this.errorFile = errorFile;
            this.appendOutput = appendOutput;
            this.appendError = appendError;
        }
    }

    private static class BackgroundJob {
        private final String command;
        private final Process process;
        private boolean doneReported;

        private BackgroundJob(String command, Process process) {
            this.command = command;
            this.process = process;
        }
    }
}
