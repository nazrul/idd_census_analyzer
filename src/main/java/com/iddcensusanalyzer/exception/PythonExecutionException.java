package com.iddcensusanalyzer.exception;

/**
 * Exception thrown when Python script execution fails.
 *
 * Covers scenarios such as:
 * - Python executable not found
 * - Script timeout
 * - Non-zero exit code
 * - Empty stdout
 */
public class PythonExecutionException extends RuntimeException {

    public PythonExecutionException(String message) {
        super(message);
    }

    public PythonExecutionException(String message, Throwable cause) {
        super(message, cause);
    }
}
