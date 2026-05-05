# Idiomatic Spring/Java Cleanup

Applied 7 improvements to align the IDD Census Analyzer with standard Spring Boot and Java conventions.

## Changes Made

### 1. Removed redundant `jackson-databind` (`build.gradle`)
`spring-boot-starter-web` already includes Jackson transitively. The explicit declaration was unnecessary and risked version conflicts.

### 2. Removed unused `Pattern` import (`IddCensusAnalyzerController.java`)
Leftover from the old regex-based markdown parser. Removed to clean up the import block.

### 3. Made CommonMark parser/renderer static finals (`IddCensusAnalyzerController.java`)
`Parser` and `HtmlRenderer` from commonmark-java are thread-safe and immutable. Previously they were being rebuilt on every request. Now they are `private static final` class-level fields, avoiding unnecessary allocations.

### 4. Fixed stale "ThreadLocal" log message (`IddCensusAnalyzerController.java`)
The Plotly HTML storage was migrated from `ThreadLocal` to `RequestContextHolder` in a previous session, but the log message still referenced `ThreadLocal`. Updated to say `RequestAttributes`.

### 5. Extracted `PythonExecutionException` to its own file
Moved from a `public static` inner class inside `PythonExecutionService` to `com.iddcensusanalyzer.exception.PythonExecutionException`. This follows standard Java convention where exceptions are top-level classes, making them discoverable and reusable (e.g., for future `@ControllerAdvice` global error handling).

### 6. Replaced custom `/health` with Spring Boot Actuator
Removed the hand-rolled `/health` endpoint and added `spring-boot-starter-actuator`. The new endpoint at `/actuator/health` provides production-grade health checking with auto-detection of subsystem health, Kubernetes probe support, and metric integration — all with zero custom code.

**Configuration added to `application.yml`:**
- Exposed `health` and `info` endpoints
- Enabled `show-details: always` for comprehensive health info
- Added `info.app` properties for application metadata

### 7. Cleaned up scattered `.log` files
Removed 8 transient test log files that were polluting the project root directory.

## Validation
Full E2E Playwright test suite (5 tests) passed successfully after all changes. The Actuator health endpoint test (TC-04) was updated to target `/actuator/health`.
