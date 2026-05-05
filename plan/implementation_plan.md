# IDD Census Analyzer — Implementation Plan

## Project Goal

Build an AI-powered US demographic intelligence dashboard for the IDD (Intellectual and Developmental Disabilities) sector. The application uses **Gemini 2.5 Flash** through **Vertex AI** with **Spring AI 1.x tool calling** to let users ask natural language questions about US state-level IDD-related demographics, fetch relevant US Census ACS disability data, and generate interactive Plotly visualizations using Python 3.13.

---

## Architecture Overview

```
┌──────────────────┐         ┌──────────────────────────────┐         ┌──────────────────┐
│                  │  HTMX   │                              │ Spring  │                  │
│     Browser      │────────▶│     Spring Boot 3.4 App      │───AI───▶│   Vertex AI      │
│  (Thymeleaf +    │◀────────│                              │◀────────│   Gemini 2.5     │
│   HTMX +         │  HTML   │  Controller ─▶ ChatClient    │  Tool   │   Flash          │
│   Tailwind CSS)  │ Fragment│                              │ Calling │                  │
└──────────────────┘         └──────────┬──────────┬────────┘         └──────────────────┘
                                        │          │
                              ┌─────────▼┐    ┌───▼──────────────┐
                              │  Tool 1   │    │    Tool 2        │
                              │  Census   │    │    Python        │
                              │  Data     │    │    Plotly         │
                              │  Tool     │    │    Tool           │
                              └─────┬─────┘    └───┬──────────────┘
                                    │              │
                              ┌─────▼─────┐    ┌───▼──────────────┐
                              │ US Census │    │ Python 3.13      │
                              │ Bureau    │    │ .idd_census_      │
                              │ REST API  │    │ analyzer_venv    │
                              │ (ACS      │    │                  │
                              │  S1810)   │    │ plotter.py       │
                              └───────────┘    │ (pandas + Plotly)│
                                               └──────────────────┘
```

### Tool-Calling Flow (Sequence)

```mermaid
sequenceDiagram
    participant User as Browser (HTMX)
    participant Controller as IddCensusAnalyzerController
    participant ChatClient as Spring AI ChatClient
    participant Gemini as Gemini 2.5 Flash
    participant CensusTool as CensusDataTool
    participant CensusAPI as Census Bureau API
    participant PlotlyTool as PythonPlotlyTool
    participant PythonSvc as PythonExecutionService
    participant Python as plotter.py

    User->>Controller: POST /ask (query)
    Controller->>ChatClient: prompt().user(query).call()
    ChatClient->>Gemini: Send query + tool definitions
    Gemini->>ChatClient: Tool call: getIddStateData()
    ChatClient->>CensusTool: Invoke getIddStateData()
    CensusTool->>CensusAPI: GET ACS S1810 state data
    CensusAPI-->>CensusTool: Raw Census JSON
    CensusTool-->>ChatClient: Return Census JSON
    ChatClient->>Gemini: Send tool result
    Gemini->>ChatClient: Tool call: generateInteractiveVisuals(json)
    ChatClient->>PlotlyTool: Invoke generateInteractiveVisuals()
    PlotlyTool->>PythonSvc: executePlotter(censusJson)
    PythonSvc->>Python: ProcessBuilder → plotter.py <tempfile>
    Python-->>PythonSvc: Plotly HTML (stdout)
    PythonSvc-->>PlotlyTool: HTML fragment
    PlotlyTool-->>ChatClient: Return HTML
    ChatClient->>Gemini: Send tool result
    Gemini-->>ChatClient: Final response (analysis + HTML)
    ChatClient-->>Controller: Response content
    Controller-->>User: HTML fragment (HTMX swap)
```

---

## Technology Stack

| Layer | Technology | Version |
|---|---|---|
| Language | Java | 21 |
| Framework | Spring Boot | 3.4.5 |
| AI Integration | Spring AI | 1.0.0 |
| LLM | Gemini 2.5 Flash | via Vertex AI |
| Vertex AI Region | us-east1 | — |
| Build | Gradle | 8.13 |
| Server Rendering | Thymeleaf | (Spring Boot managed) |
| Partial Updates | HTMX | 2.0.4 |
| CSS | Tailwind CSS | CDN |
| Data Visualization | Python 3.13 + pandas + Plotly | — |
| E2E Testing | Playwright Java | 1.52.0 |

---

## Data Source

**US Census Bureau API** — ACS 5-Year Subject Table **S1810** (Disability Characteristics)

### Why Cognitive Difficulty?

The Census does not collect data labeled "IDD." **Cognitive Difficulty** from S1810 is the closest available proxy for intellectual and developmental disabilities in public Census data. The application transparently states this in the UI and all generated responses.

### Census Variables

| Variable | Description |
|---|---|
| `NAME` | State name |
| `state` | State FIPS code |
| `S1810_C01_004E` | Estimate: population with cognitive difficulty |
| `S1810_C03_004E` | Percent with cognitive difficulty (fallback if unavailable) |

### API URL Pattern

**Primary** (with percent):
```
https://api.census.gov/data/2024/acs/acs5/subject?get=NAME,S1810_C01_004E,S1810_C03_004E&for=state:*&key={KEY}
```

**Fallback** (estimate only):
```
https://api.census.gov/data/2024/acs/acs5/subject?get=NAME,S1810_C01_004E&for=state:*&key={KEY}
```

---

## Project Structure

```
idd_census_analyzer/
├── plan/
│   └── implementation_plan.md        ← This document
├── build.gradle                      # Gradle build definition
├── settings.gradle                   # rootProject.name = 'idd_census_analyzer'
├── gradlew                           # Gradle wrapper (macOS)
├── gradle/wrapper/
│   └── gradle-wrapper.properties     # Gradle 8.13
├── .gitignore
├── README.md
└── src/
    ├── main/
    │   ├── java/com/iddcensusanalyzer/
    │   │   ├── IddCensusAnalyzerApplication.java
    │   │   ├── config/
    │   │   │   └── GeminiConfig.java
    │   │   ├── controller/
    │   │   │   └── IddCensusAnalyzerController.java
    │   │   ├── service/
    │   │   │   └── PythonExecutionService.java
    │   │   └── tools/
    │   │       ├── CensusDataTool.java
    │   │       └── PythonPlotlyTool.java
    │   └── resources/
    │       ├── application.yml
    │       ├── python/
    │       │   └── plotter.py
    │       └── templates/
    │           └── index.html
    └── test/
        └── java/com/iddcensusanalyzer/
            ├── IddCensusAnalyzerE2ETest.java
            └── pages/
                └── DashboardPage.java
```

---

## Component Details

### 1. Main Application

**File:** `IddCensusAnalyzerApplication.java`
**Package:** `com.iddcensusanalyzer`

Standard `@SpringBootApplication` entry point. No custom configuration beyond what Spring Boot auto-configures.

---

### 2. Gemini Configuration

**File:** `config/GeminiConfig.java`

- Creates a `ChatClient` bean using `ChatClient.Builder`
- Sets a default system prompt instructing Gemini to:
  - Act as an IDD Census Analyzer assistant
  - Use Census data tool for demographic questions
  - Use Plotly tool after fetching data
  - Be transparent about cognitive difficulty as an IDD proxy
  - Return HTML-friendly content
- Registers both `CensusDataTool` and `PythonPlotlyTool` as `defaultTools`
- Temperature: 0.2 (low for factual responses)

---

### 3. Census Data Tool

**File:** `tools/CensusDataTool.java`

- Annotated with `@Tool` for Spring AI declarative tool calling
- Method: `getIddStateData()` — no parameters needed (always fetches national dataset)
- Uses `RestClient` to call the Census API
- Primary/fallback URL strategy for robustness
- Reads `CENSUS_API_KEY` from environment via `@Value`
- Validates API key is present at construction time
- Logs call duration without exposing the API key
- Returns raw Census JSON string or `ERROR:` prefixed message on failure

---

### 4. Python Plotly Tool

**File:** `tools/PythonPlotlyTool.java`

- Annotated with `@Tool` for Spring AI declarative tool calling
- Method: `generateInteractiveVisuals(String censusJson)`
- Parameter annotated with `@ToolParam` for LLM description
- Delegates entirely to `PythonExecutionService`
- Wraps exceptions into user-friendly error messages
- Logs execution duration

---

### 5. Python Execution Service

**File:** `service/PythonExecutionService.java`

**Responsibilities:**

| Concern | Implementation |
|---|---|
| Path resolution | Project root via `user.dir`, venv via configurable path |
| Input passing | Write Census JSON to temp file (avoids arg size limits) |
| Process execution | `ProcessBuilder` with separate stdout/stderr capture |
| Timeout | Configurable (default 120s), `destroyForcibly()` on timeout |
| Validation | Checks Python executable and plotter.py exist before execution |
| Cleanup | `finally` block deletes temp file |
| Error handling | Custom `PythonExecutionException` with descriptive messages |

**Python Path Resolution Priority:**
1. `app.python.executable-path` from application.yml (if set)
2. Default: `${project.root}/.idd_census_analyzer_venv/bin/python3`

---

### 6. Python Plotter

**File:** `src/main/resources/python/plotter.py`

**Input:** Path to JSON file (Census API 2D array format)

**Processing:**
1. Read and parse Census JSON
2. Create pandas DataFrame from 2D array (first row = headers)
3. Rename columns to human-readable names
4. Convert numeric fields safely with `pd.to_numeric(errors='coerce')`
5. Map FIPS codes → two-letter state abbreviations (required for Plotly choropleth)
6. Drop rows with missing data

**Output (stdout):** Combined HTML fragment:
```html
<script src="https://cdn.plot.ly/plotly-latest.min.js"></script>
<div class="grid grid-cols-1 xl:grid-cols-2 gap-6">
  <div class="bg-slate-800/50 ...">
    <!-- Choropleth map -->
  </div>
  <div class="bg-slate-800/50 ...">
    <!-- Top 10 bar chart -->
  </div>
</div>
```

**Visualizations:**
1. **US Choropleth Map** — Viridis color scale, dark template, hover data with percent
2. **Top 10 Bar Chart** — Horizontal bars, formatted population counts, Viridis colors

---

### 7. Controller

**File:** `controller/IddCensusAnalyzerController.java`

| Endpoint | Method | Purpose |
|---|---|---|
| `/` | GET | Renders `index.html` dashboard |
| `/ask` | POST | Processes query via ChatClient, returns HTML fragment |
| `/health` | GET | Returns JSON health status |

**POST /ask behavior:**
- Accepts form parameter `query`
- Calls `chatClient.prompt().user(query).call().content()`
- Tools are automatically available via `defaultTools` config
- Returns success fragment with timing info or error fragment
- All exceptions caught and returned as user-friendly error HTML

> **Security Note:** Raw HTML from Gemini/tools is injected directly into the page. Production deployments must add HTML sanitization and CSP headers.

---

### 8. Dashboard UI

**File:** `templates/index.html`

**Design:** Dark mode enterprise dashboard with glassmorphism

| Feature | Implementation |
|---|---|
| CSS Framework | Tailwind CSS (CDN) |
| Font | Inter (Google Fonts) |
| Partial updates | HTMX 2.0.4 |
| Color scheme | Slate/Indigo dark mode |
| Cards | Glass morphism (backdrop blur) |
| Header | Animated gradient border |
| Input | Query input with suggested query buttons |
| Loading | Spinner + pulse glow overlay |
| Responsive | Grid: `xl:grid-cols-2` (desktop) → `grid-cols-1` (mobile) |
| Plotly resize | Auto-resize on HTMX swap |

**HTMX Flow:**
1. Form `hx-post="/ask"` with `hx-target="#result-container"`
2. `hx-indicator` shows loading state on submit button
3. Additional loading overlay shown via HTMX events
4. Response HTML fragment swapped into result container
5. Plotly charts auto-resized after swap

---

### 9. Playwright CLI Integration & E2E Tests

The project uses **Playwright Java** both as a test library and via its **CLI** for browser management, code generation, and debugging.

#### 9.1 Playwright CLI Overview

Playwright Java ships with a built-in CLI (`com.microsoft.playwright.CLI`) that provides:

| Command | Purpose |
|---|---|
| `install` | Download browser binaries (Chromium, Firefox, WebKit) |
| `install chromium` | Download only Chromium |
| `install --with-deps` | Download browsers + OS-level dependencies |
| `codegen` | Launch interactive code generator — record browser actions |
| `open` | Open a URL in a Playwright-managed browser |
| `screenshot` | Capture a screenshot of a URL |
| `pdf` | Generate a PDF of a URL |

#### 9.2 Gradle Task for Playwright CLI

A custom Gradle task `installPlaywright` invokes the CLI to download browser binaries:

```groovy
// In build.gradle
task installPlaywright(type: JavaExec) {
    description = 'Install Playwright browser binaries (Chromium by default)'
    group = 'verification'
    classpath = sourceSets.test.runtimeClasspath
    mainClass = 'com.microsoft.playwright.CLI'
    args = ['install', 'chromium']
}

// Ensure browsers are installed before tests run
tasks.named('test') {
    dependsOn installPlaywright
}
```

This means `./gradlew test` will automatically install Chromium if not already present.

#### 9.3 Playwright CLI Usage (Manual)

**Install browsers:**
```bash
# Install all browsers
./gradlew installPlaywright

# Or invoke CLI directly for specific browsers
./gradlew exec -PmainClass=com.microsoft.playwright.CLI --args="install"
./gradlew exec -PmainClass=com.microsoft.playwright.CLI --args="install chromium"
./gradlew exec -PmainClass=com.microsoft.playwright.CLI --args="install firefox"
```

**Record a test with Codegen:**
```bash
# Launch the Playwright code generator against the running app
./gradlew exec -PmainClass=com.microsoft.playwright.CLI --args="codegen http://localhost:8080"
```
This opens a browser with a recording toolbar. Every click, input, and navigation is recorded and converted into Java test code that can be pasted directly into test files.

**Take a screenshot:**
```bash
./gradlew exec -PmainClass=com.microsoft.playwright.CLI --args="screenshot http://localhost:8080 dashboard.png"
```

**Generate a PDF:**
```bash
./gradlew exec -PmainClass=com.microsoft.playwright.CLI --args="pdf http://localhost:8080 dashboard.pdf"
```

#### 9.4 Page Object Model

**File:** `pages/DashboardPage.java`

| Method | Purpose |
|---|---|
| `navigateToDashboard(baseUrl)` | Navigate and wait for input visible |
| `submitQuery(query)` | Fill input and click submit |
| `waitForResult()` | Wait for `#result-content` (120s timeout for full tool-calling flow) |
| `hasPlotlyGraph()` | Check for `.js-plotly-plot` elements |
| `getPlotlyGraphCount()` | Count Plotly graph elements |
| `getResultText()` | Get text content of result |
| `hasTitleContaining(text)` | Verify page title |
| `hasResultContent()` | Check if result area has content |

#### 9.5 E2E Test Class

**File:** `IddCensusAnalyzerE2ETest.java`

| Test | Assertion |
|---|---|
| `dashboardLoads` | Title contains "IDD Census Analyzer" |
| `fullQueryFlowProducesVisualizations` | Result has content, ≥1 Plotly graph, ≥2 Plotly visuals |

**Test lifecycle:**
- `@BeforeAll` — Create `Playwright` instance + launch headless Chromium
- `@BeforeEach` — Create fresh `BrowserContext` + `Page` (test isolation)
- `@AfterEach` — Close context
- `@AfterAll` — Close browser + Playwright

Uses `@SpringBootTest(RANDOM_PORT)` with `@LocalServerPort` injection.

#### 9.6 Playwright Test Configuration Options

For debugging and CI, the test can be configured via environment variables:

| Env Variable | Effect |
|---|---|
| `HEADED=true` | Run tests with visible browser window |
| `PWDEBUG=1` | Launch Playwright Inspector for step-through debugging |
| `BROWSER=firefox` | Run tests in Firefox instead of Chromium |

Example headful debugging:
```bash
HEADED=true PWDEBUG=1 ./gradlew test --tests "*E2ETest*"
```

#### 9.7 Tracing (for CI debugging)

Playwright supports tracing to capture a full execution timeline (screenshots, DOM snapshots, network requests). This is especially useful for debugging failed CI tests:

```java
// In test setup
context = browser.newContext();
context.tracing().start(new Tracing.StartOptions()
    .setScreenshots(true)
    .setSnapshots(true)
    .setSources(true));

// In teardown (on failure)
context.tracing().stop(new Tracing.StopOptions()
    .setPath(Paths.get("build/test-results/trace.zip")));
```

View traces: `./gradlew exec -PmainClass=com.microsoft.playwright.CLI --args="show-trace build/test-results/trace.zip"`

---

## Configuration (application.yml)

```yaml
spring:
  config:
    import: optional:file:./config/api-keys.yml   # External API keys file

  ai:
    vertex:
      ai:
        gemini:
          project-id: vertex-dev-468112
          credentials-uri: file:vertex-api-key.json  # Local credentials file
          location: us-east1
          chat:
            options:
              model: gemini-2.5-flash
              temperature: 0.2

# Census API key loaded from config/api-keys.yml

app.python:
  executable-path: ""          # Override for non-standard locations
  timeout-seconds: 120
```

---

## Authentication & Secrets

All secrets are read from **local config files** — no environment variables needed.

| Secret | Source File | Required |
|---|---|---|
| Vertex AI credentials | `vertex-api-key.json` (project root) | ✅ |
| Google Cloud project ID | `application.yml` → `project-id` | ✅ |
| Census API key | `config/api-keys.yml` → `census.api.key` | ✅ |

Both `vertex-api-key.json` and `config/api-keys.yml` are in `.gitignore`.

---

## Error Handling Matrix

| Error Condition | Where Handled | User Impact |
|---|---|---|
| Missing `CENSUS_API_KEY` | `CensusDataTool` constructor | App fails to start with clear message |
| Missing Google credentials | Spring AI auto-config | App fails to start |
| Census API failure (primary) | `CensusDataTool.getIddStateData()` | Auto-fallback to secondary URL |
| Census API failure (both) | `CensusDataTool.getIddStateData()` | Returns `ERROR:` string to Gemini |
| Missing Python venv | `PythonExecutionService.validatePath()` | Descriptive exception |
| Missing plotter.py | `PythonExecutionService.validatePath()` | Descriptive exception |
| Python script error | `PythonExecutionService.executeProcess()` | stderr captured, returned as error |
| Python timeout | `PythonExecutionService.executeProcess()` | Process killed, timeout error |
| Gemini/tool failure | `IddCensusAnalyzerController.ask()` | User-friendly error HTML fragment |
| Empty/blank query | `IddCensusAnalyzerController.ask()` | Prompt to enter a question |

---

## Logging Strategy

| What | Level | Logged |
|---|---|---|
| User queries | INFO | Full query text |
| Census API calls | INFO/DEBUG | Start, duration, success/failure |
| Python execution | INFO/DEBUG | Start, duration, output size |
| Tool failures | ERROR | Exception message + stack trace |
| API key values | — | ❌ Never logged |
| Credential paths | — | ❌ Never logged |

---

## Gradle Dependencies & Playwright CLI Task

```groovy
dependencies {
    // Core
    implementation 'org.springframework.boot:spring-boot-starter-web'
    implementation 'org.springframework.boot:spring-boot-starter-thymeleaf'

    // Spring AI 1.0 - Vertex AI Gemini
    implementation 'org.springframework.ai:spring-ai-starter-model-vertex-ai-gemini'

    // JSON
    implementation 'com.fasterxml.jackson.core:jackson-databind'

    // Testing
    testImplementation 'org.springframework.boot:spring-boot-starter-test'
    testImplementation 'com.microsoft.playwright:playwright:1.52.0'
}

// Playwright CLI — install browser binaries
task installPlaywright(type: JavaExec) {
    description = 'Install Playwright browser binaries'
    group = 'verification'
    classpath = sourceSets.test.runtimeClasspath
    mainClass = 'com.microsoft.playwright.CLI'
    args = ['install', 'chromium']
}

tasks.named('test') {
    dependsOn installPlaywright
}
```

Managed by Spring AI BOM `1.0.0` and Spring Boot `3.4.5` plugin.

---

## Security Considerations (Prototype)

> [!WARNING]
> This is a learning prototype. The following must be addressed for production:

- **HTML Injection:** Raw Plotly HTML is injected via `th:utext` / HTMX swap. Add sanitization.
- **CSP Headers:** No Content Security Policy. Add restrictive CSP.
- **API Key Scope:** Census API key and Google credentials should be restricted.
- **Python Sandboxing:** Python execution is not sandboxed. Consider containers.
- **Input Validation:** No server-side query validation beyond blank check.
- **Rate Limiting:** No rate limiting on `/ask` endpoint.

---

## Setup & Run

```bash
# 1. Place config files
#    - vertex-api-key.json   → project root (Vertex AI credentials)
#    - config/api-keys.yml   → Census API key

# 2. Python virtual environment (one-time)
python3.13 -m venv .idd_census_analyzer_venv
source .idd_census_analyzer_venv/bin/activate
pip install pandas plotly requests

# 3. Install Playwright browsers (one-time)
./gradlew installPlaywright

# 4. Build & run
./gradlew clean build
./gradlew bootRun
# → http://localhost:8080
```

---

## Verification Plan

### Automated Tests
```bash
# Run all tests (Playwright browsers auto-installed via installPlaywright task)
./gradlew test

# Run only E2E tests
./gradlew test --tests "*E2ETest*"

# Run E2E tests with visible browser (for debugging)
HEADED=true ./gradlew test --tests "*E2ETest*"

# Run with Playwright Inspector (step-through debugging)
PWDEBUG=1 ./gradlew test --tests "*E2ETest*"
```

### Playwright CLI Verification
```bash
# Record a new test interactively (against running app)
./gradlew bootRun &
./gradlew exec -PmainClass=com.microsoft.playwright.CLI --args="codegen http://localhost:8080"

# Take a screenshot of the dashboard
./gradlew exec -PmainClass=com.microsoft.playwright.CLI --args="screenshot http://localhost:8080 dashboard.png"

# View a trace file from a failed test
./gradlew exec -PmainClass=com.microsoft.playwright.CLI --args="show-trace build/test-results/trace.zip"
```

### Manual Verification
1. Open http://localhost:8080
2. Verify dark-mode dashboard renders correctly
3. Submit: "Show me the national IDD demographic distribution"
4. Verify:
   - Loading indicator appears
   - Gemini response with analysis text appears
   - US choropleth map renders (interactive)
   - Top 10 bar chart renders (interactive)
   - Both charts are responsive
5. Check `/health` endpoint returns JSON status
6. Test error cases: missing API key, Python venv not set up
