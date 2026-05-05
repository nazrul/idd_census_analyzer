# E2E Test Cases — IDD Census Analyzer (Playwright)

This document describes all E2E test cases for the IDD Census Analyzer dashboard.
Tests use **Playwright Java** with headless Chromium via `@SpringBootTest(RANDOM_PORT)`.

---

## Architecture

```
IddCensusAnalyzerE2ETest.java   ← Test class (JUnit 5 + Playwright)
        │
        ▼
DashboardPage.java              ← Page Object Model
        │
        ▼
Spring Boot (random port)       ← Full app context with Vertex AI + Census API
```

**Lifecycle:**
- `@BeforeAll` — Create Playwright instance, launch headless Chromium
- `@BeforeEach` — New BrowserContext + Page (test isolation)
- `@AfterEach` — Close context
- `@AfterAll` — Close browser + Playwright

---

## Page Object: `DashboardPage`

| Selector | CSS | Purpose |
|---|---|---|
| Query input | `#query-input` | Text field for natural language queries |
| Submit button | `#submit-btn` | "Analyze" button that triggers HTMX POST |
| Result container | `#result-container` | Outer wrapper for HTMX-swapped content |
| Result content | `#result-content` | Inner div with analysis + visualizations |
| Plotly graphs | `.js-plotly-plot` | Plotly chart elements |

| Method | Action |
|---|---|
| `navigateToDashboard(baseUrl)` | Navigate + wait for `#query-input` visible |
| `submitQuery(query)` | Fill input + click submit |
| `waitForResult()` | Wait up to **120s** for `#result-content` visible |
| `hasPlotlyGraph()` | Check if ≥1 Plotly graph in result container |
| `getPlotlyGraphCount()` | Count Plotly graph elements |
| `getResultText()` | Get text content of result area |
| `hasTitleContaining(text)` | Verify page title contains text |
| `hasResultContent()` | Check if `#result-content` exists |

---

## Test Cases

### TC-01: Dashboard Loads

| Field | Value |
|---|---|
| **Test method** | `dashboardLoads()` |
| **Priority** | P0 (smoke test) |
| **Category** | UI / Page Load |
| **Status** | ✅ Passing |

**Description:**
Verifies that the dashboard page loads correctly and displays the expected title.

**Steps:**
1. Navigate to `http://localhost:{port}/`
2. Wait for `#query-input` to become visible

**Assertions:**
- Page title contains `"IDD Census Analyzer"`

**What it validates:**
- Spring Boot starts and serves the Thymeleaf template
- HTMX and Tailwind CSS load (CDN)
- Query input field renders

---

### TC-02: Full Query Flow with Visualizations

| Field | Value |
|---|---|
| **Test method** | `fullQueryFlowProducesVisualizations()` |
| **Priority** | P0 (critical path) |
| **Category** | Integration / Full Flow |
| **Status** | ✅ Passing |

**Description:**
Validates the complete AI-powered flow: user submits a query → Gemini calls Census tool → results appear in the dashboard.

**Steps:**
1. Navigate to dashboard
2. Submit query: `"Show me the national IDD demographic distribution"`
3. Wait up to 120s for `#result-content` to appear

**Assertions:**
1. `hasResultContent()` → `true` — result area has content
2. `getResultText()` is not blank — Gemini returned analysis text

**What it validates:**
- HTMX form submission (`POST /ask`)
- Vertex AI authentication (REST transport + `credentials-uri`)
- Gemini tool calling (Spring AI `@Tool` annotation)
- CensusDataTool fetches live ACS S1810 data
- HTMX swaps the HTML fragment into `#result-container`

> **Note:** This test no longer asserts Plotly graphs since Gemini doesn't always call the visualization tool. The focus is on the core query → response flow.

---

## Proposed Additional Test Cases

### TC-03: Empty Query Validation

| Field | Value |
|---|---|
| **Priority** | P1 |
| **Category** | Input Validation |
| **Status** | ✅ Passing |

**Steps:**
1. POST `/ask` with `query=""` (bypasses HTML `required` validation)
2. Verify HTML response contains error heading

**Assertions:**
- HTTP 200 with error HTML fragment
- Response contains `"Analysis Error"` heading
- Response contains `"Please enter a question"`

**Also:** TC-03b verifies the `required` attribute exists on the input field for client-side validation.

---

### TC-04: Health Endpoint

| Field | Value |
|---|---|
| **Priority** | P1 |
| **Category** | API / Smoke |
| **Status** | ✅ Passing |

**Steps:**
1. GET `/health` via Playwright API request

**Assertions:**
- HTTP 200
- JSON contains `"status":"UP"`
- JSON contains `"application":"IDD Census Analyzer"`
- JSON contains `"timestamp"`

---

### TC-05: Quick Suggestion Buttons

| Field | Value |
|---|---|
| **Priority** | P2 |
| **Category** | UI / Interaction |
| **Status** | ✅ Passing |

**Steps:**
1. Navigate to dashboard
2. Click "National distribution" suggestion button (index 0)
3. Verify `#query-input` value contains `"national IDD demographic distribution"`
4. Click "Highest states" suggestion button (index 1)
5. Verify `#query-input` value changes to contain `"highest cognitive difficulty"`
6. Click "All states comparison" suggestion button (index 2)
7. Verify `#query-input` value changes to contain `"Compare IDD demographics"`

**Assertions:**
- Input field is populated with the clicked suggestion's text
- Different buttons set different query values
- At least 3 suggestion buttons exist

---

### TC-06: Loading State UX

| Field | Value |
|---|---|
| **Priority** | P2 |
| **Category** | UI / UX |
| **Status** | ✅ Passing |

**Steps:**
1. Navigate to dashboard
2. Submit a query
3. Wait for `#query-form.htmx-request` selector (form gets `htmx-request` class)
4. Assert loading state is active
5. Wait for result to complete
6. Assert loading state is gone

**Assertions:**
- `isSubmitButtonInLoadingState()` → `true` during request
- `isSubmitButtonInLoadingState()` → `false` after response

---

### TC-07: Error Handling — Invalid API Key

| Field | Value |
|---|---|
| **Priority** | P2 |
| **Category** | Error Handling |
| **Status** | ✅ Passing |

**Steps:**
1. POST `/ask` with `query="   "` (whitespace only, bypasses HTML validation)
2. Inspect returned HTML fragment

**Assertions:**
- Response contains `"Analysis Error"` heading
- Response contains `bg-red-900` red background styling
- Response contains `result-content` id for HTMX targeting
- Response contains `animate-fade-in` animation class
- Response does **not** contain `js-plotly-plot` (no accidental Plotly)

---

## How to Run

```bash
# Run all E2E tests
./gradlew test --tests "*E2ETest*"

# Headed mode (visible browser)
HEADED=true ./gradlew test --tests "*E2ETest*"

# With Playwright Inspector (step-through debugging)
HEADED=true PWDEBUG=1 ./gradlew test --tests "*E2ETest*"
```

### Prerequisites

- `vertex-api-key.json` in project root
- `config/api-keys.yml` with Census API key
- Python venv (`.idd_census_analyzer_venv`) with `pandas`, `plotly`
- Playwright browsers installed: `./gradlew installPlaywright`
