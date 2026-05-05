package com.iddcensusanalyzer.service;

import com.iddcensusanalyzer.exception.PythonExecutionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.concurrent.TimeUnit;

/**
 * Service for executing Python scripts in a local virtual environment.
 *
 * Handles:
 * - Resolving the Python executable and plotter.py paths
 * - Writing Census JSON to a temporary file (avoids command-line argument size limits)
 * - Executing the Python script via ProcessBuilder
 * - Capturing stdout (Plotly HTML) and stderr (errors)
 * - Applying a timeout to prevent hanging processes
 * - Cleaning up temporary files
 */
@Service
public class PythonExecutionService {

    private static final Logger log = LoggerFactory.getLogger(PythonExecutionService.class);

    private static final String DEFAULT_VENV_NAME = ".idd_census_analyzer_venv";
    private static final String PYTHON_BINARY = "bin/python3";
    private static final String PLOTTER_SCRIPT = "src/main/resources/python/plotter.py";

    private final String customPythonPath;
    private final int timeoutSeconds;

    public PythonExecutionService(
            @Value("${app.python.executable-path:}") String customPythonPath,
            @Value("${app.python.timeout-seconds:120}") int timeoutSeconds) {
        this.customPythonPath = customPythonPath;
        this.timeoutSeconds = timeoutSeconds;
        log.info("PythonExecutionService initialized (timeout: {}s)", timeoutSeconds);
    }

    /**
     * Executes plotter.py with the given Census JSON data.
     *
     * @param censusJson Raw Census JSON string
     * @return HTML fragment containing Plotly visualizations (from Python stdout)
     * @throws PythonExecutionException if execution fails
     */
    public String executePlotter(String censusJson) {
        Path projectRoot = resolveProjectRoot();
        Path pythonExecutable = resolvePythonExecutable(projectRoot);
        Path plotterScript = resolvePlotterScript(projectRoot);

        // Validate paths
        validatePath(pythonExecutable, "Python executable");
        validatePath(plotterScript, "plotter.py script");

        Path tempFile = null;
        try {
            // Write Census JSON to a temporary file to avoid command-line size limits
            tempFile = Files.createTempFile("census_data_", ".json");
            Files.writeString(tempFile, censusJson);
            log.info("[PYTHON] Census JSON written to temp file: {} ({} bytes)",
                    tempFile.getFileName(), censusJson.length());

            // Build and execute the Python process
            return executeProcess(pythonExecutable, plotterScript, tempFile, projectRoot);

        } catch (IOException e) {
            throw new PythonExecutionException("Failed to create temporary file for Census data: " + e.getMessage(), e);
        } finally {
            // Clean up temporary file
            if (tempFile != null) {
                try {
                    Files.deleteIfExists(tempFile);
                    log.debug("Temporary file cleaned up: {}", tempFile.getFileName());
                } catch (IOException e) {
                    log.warn("Failed to clean up temporary file: {}", tempFile, e);
                }
            }
        }
    }

    private String executeProcess(Path pythonExecutable, Path plotterScript, Path inputFile, Path workDir) {
        log.info("[PYTHON] >>> Starting Python process: {} {} {}",
                pythonExecutable.getFileName(), plotterScript.getFileName(), inputFile.getFileName());
        long startTime = System.currentTimeMillis();

        Path stdoutFile = null;
        Path stderrFile = null;
        try {
            stdoutFile = Files.createTempFile("python_stdout_", ".html");
            stderrFile = Files.createTempFile("python_stderr_", ".log");

            ProcessBuilder processBuilder = new ProcessBuilder(
                    pythonExecutable.toString(),
                    plotterScript.toString(),
                    inputFile.toString()
            );
            processBuilder.directory(workDir.toFile());
            processBuilder.redirectOutput(stdoutFile.toFile());
            processBuilder.redirectError(stderrFile.toFile());

            Process process = processBuilder.start();

            boolean completed = process.waitFor(timeoutSeconds, TimeUnit.SECONDS);
            long duration = System.currentTimeMillis() - startTime;

            // Capture stdout and stderr
            String stdout = Files.readString(stdoutFile);
            String stderr = Files.readString(stderrFile);

            if (!completed) {
                process.destroyForcibly();
                throw new PythonExecutionException(
                        String.format("Python script timed out after %ds. Consider increasing app.python.timeout-seconds.", timeoutSeconds));
            }

            int exitCode = process.exitValue();

            if (exitCode != 0) {
                log.error("[PYTHON] !!! Script failed with exit code {} in {}ms", exitCode, duration);
                log.error("[PYTHON] stderr: {}", stderr);
                throw new PythonExecutionException(
                        String.format("Python script exited with code %d. Error: %s", exitCode,
                                stderr.isBlank() ? "No error output" : stderr.trim()));
            }

            if (stdout.isBlank()) {
                log.warn("[PYTHON] !!! Script produced no output in {}ms", duration);
                throw new PythonExecutionException("Python script produced no output. Check plotter.py for issues.");
            }

            log.info("[PYTHON] <<< Script completed in {}ms (stdout: {} chars, stderr: {} chars)",
                    duration, stdout.length(), stderr.length());
            if (!stderr.isBlank()) {
                log.debug("[PYTHON] stderr (non-fatal): {}", stderr.trim());
            }

            return stdout;

        } catch (IOException e) {
            throw new PythonExecutionException("Failed to start Python process: " + e.getMessage(), e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new PythonExecutionException("Python execution was interrupted", e);
        } finally {
            if (stdoutFile != null) {
                try { Files.deleteIfExists(stdoutFile); } catch (IOException ignored) {}
            }
            if (stderrFile != null) {
                try { Files.deleteIfExists(stderrFile); } catch (IOException ignored) {}
            }
        }
    }

    /**
     * Resolves the project root directory.
     * Uses the current working directory, which should be the project root when running via Gradle.
     */
    private Path resolveProjectRoot() {
        Path projectRoot = Paths.get(System.getProperty("user.dir"));
        log.debug("Project root resolved to: {}", projectRoot);
        return projectRoot;
    }

    /**
     * Resolves the Python executable path.
     * Priority: custom path from config > default venv path.
     */
    private Path resolvePythonExecutable(Path projectRoot) {
        if (customPythonPath != null && !customPythonPath.isBlank()) {
            Path customPath = Paths.get(customPythonPath);
            log.debug("Using custom Python path: {}", customPath);
            return customPath;
        }
        Path defaultPath = projectRoot.resolve(DEFAULT_VENV_NAME).resolve(PYTHON_BINARY);
        log.debug("Using default Python venv path: {}", defaultPath);
        return defaultPath;
    }

    /**
     * Resolves the plotter.py script path.
     */
    private Path resolvePlotterScript(Path projectRoot) {
        return projectRoot.resolve(PLOTTER_SCRIPT);
    }

    /**
     * Validates that a required path exists and is accessible.
     */
    private void validatePath(Path path, String description) {
        if (!Files.exists(path)) {
            throw new PythonExecutionException(
                    String.format("%s not found at: %s. " +
                            "Please ensure the Python virtual environment is set up correctly. " +
                            "See README.md for setup instructions.", description, path));
        }
        if (!Files.isReadable(path)) {
            throw new PythonExecutionException(
                    String.format("%s is not readable: %s", description, path));
        }
    }
}
