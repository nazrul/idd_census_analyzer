# IDD Census Analyzer

AI-powered US demographic intelligence dashboard for the IDD (Intellectual and Developmental Disabilities) sector.

Built with **Spring AI 1.1** tool calling, **Gemini 2.5 Flash** on **Vertex AI**, the **US Census Bureau API**, and **Python 3.13** Plotly visualizations — served through a modern **Thymeleaf + HTMX + Tailwind CSS** dashboard.

---

## Why Cognitive Difficulty as an IDD Proxy?

The US Census Bureau does not collect data specifically labeled "IDD." However, the ACS 5-Year Subject Table **S1810 (Disability Characteristics)** includes **Cognitive Difficulty**, which is the closest available proxy for intellectual and developmental disabilities in public Census data.

**This dashboard transparently uses Cognitive Difficulty as an IDD proxy.** It is not a complete measurement of IDD prevalence, but it provides meaningful demographic signal for service planning and resource allocation analysis.

---

## Architecture

```
┌──────────────┐     ┌─────────────────────┐     ┌──────────────────┐
│   Browser    │────▶│  Spring Boot App     │────▶│  Vertex AI       │
│  (HTMX UI)  │◀────│  + Spring AI         │◀────│  Gemini 2.5 Flash│
└──────────────┘     └──────┬──────┬────────┘     └──────────────────┘
                            │      │
                   ┌────────▼┐  ┌──▼───────────┐
                   │ Census  │  │ Python 3.13  │
                   │ API     │  │ plotter.py   │
                   │ (S1810) │  │ (Plotly)     │
                   └─────────┘  └──────────────┘
```

### Tool-Calling Flow

1. User enters a natural language query in the dashboard
2. HTMX sends the query to `POST /ask`
3. Spring AI forwards the query to Gemini 2.5 Flash with two registered tools
4. Gemini decides to call `getIddStateData` → CensusDataTool fetches ACS S1810 data
5. Gemini decides to call `generateInteractiveVisuals` → PythonPlotlyTool invokes plotter.py
6. plotter.py generates interactive Plotly HTML (choropleth map + bar chart)
7. Gemini returns analytical summary + visualization HTML
8. HTMX swaps the response into the dashboard

---

## Requirements

| Requirement | Version |
|---|---|
| JDK | 21 |
| Gradle | 8.x (wrapper included) |
| Python | 3.13 |
| Google Cloud Project | With Vertex AI API enabled |
| Census API Key | Free from census.gov |

---

## Setup

### 1. JDK 21

Install via [SDKMAN](https://sdkman.io/):
```bash
sdk install java 21.0.5-tem
```

Or via Homebrew:
```bash
brew install openjdk@21
```

### 2. Google Cloud / Vertex AI Credentials

Create a service account with Vertex AI permissions and download the JSON key file.

Place the credentials file in the project root as `vertex-api-key.json`:

```
idd_census_analyzer/
├── vertex-api-key.json    ← your service account key
├── build.gradle
└── ...
```

The application reads this file automatically via `spring.ai.vertex.ai.gemini.credentials-uri` in `application.yml`. The project ID is also configured there.

> **Security:** `vertex-api-key.json` is in `.gitignore` — never commit credentials to version control.

Ensure the **Vertex AI API** is enabled in your Google Cloud project.

### 3. Census API Key

Get a free API key from: https://api.census.gov/data/key_signup.html

Edit `config/api-keys.yml` and add your key:

```yaml
census:
  api:
    key: "your-actual-census-api-key"
```

> **Security:** `config/api-keys.yml` is in `.gitignore` — never commit API keys to version control.

### 4. Python 3.13 Virtual Environment

Create the virtual environment:
```bash
python3.13 -m venv .idd_census_analyzer_venv
```

Activate it:
```bash
source .idd_census_analyzer_venv/bin/activate
```

Install dependencies:
```bash
pip install pandas plotly requests
```

Verify:
```bash
.idd_census_analyzer_venv/bin/python3 --version
.idd_census_analyzer_venv/bin/python3 -c "import pandas, plotly; print('Python dependencies OK')"
```

> **Note:** The Spring app does not create or manage the virtual environment. It only uses it if it already exists.

### 5. Gradle Wrapper (optional)

Generate the Gradle wrapper if not present:
```bash
gradle wrapper --gradle-version 8.13
```

---

## Running the Application

### Build
```bash
./gradlew clean build
```

### Run
```bash
./gradlew bootRun
```

> Make sure `vertex-api-key.json` and `config/api-keys.yml` are in place before running.

Open: **http://localhost:8080**

---

## Example Queries

- "Show me the national IDD demographic distribution"
- "Which states have the highest cognitive difficulty population?"
- "Compare IDD demographics across all US states"
- "What is the state-level disability landscape in the US?"

---

## Running Playwright Tests

### Install Playwright Browsers

Using Gradle:
```bash
./gradlew exec -PmainClass=com.microsoft.playwright.CLI --args="install chromium"
```

Or directly:
```bash
mvn exec:java -e -Dexec.mainClass=com.microsoft.playwright.CLI -Dexec.args="install"
```

### Run Tests
```bash
./gradlew test
```

> **Note:** E2E tests require all environment variables set and the Python venv configured.

---

## Troubleshooting

| Issue | Solution |
|---|---|
| `Census API key is not configured` | Set `CENSUS_API_KEY` environment variable |
| `GOOGLE_APPLICATION_CREDENTIALS not set` | Export the path to your service account JSON |
| `Python executable not found` | Create the `.idd_census_analyzer_venv` virtual environment |
| `ModuleNotFoundError: pandas` | Run `pip install pandas plotly` in the venv |
| `plotter.py not found` | Ensure you're running from the project root |
| `Python script timed out` | Increase `app.python.timeout-seconds` in application.yml |
| `Vertex AI authentication failed` | Verify credentials file and project permissions |
| `Census API returned error` | Verify API key and check Census API status |

---

## Security Considerations

This is a **learning prototype**. For production deployments, review:

- **HTML Sanitization**: Raw Plotly HTML is injected into the page. Use a sanitizer in production.
- **Content Security Policy (CSP)**: Add CSP headers to restrict script sources.
- **API Key Restrictions**: Restrict Census API key and Google credentials to specific IPs/services.
- **Vertex AI IAM**: Use least-privilege IAM roles for the service account.
- **Tool Execution Sandboxing**: Python execution is not sandboxed. Consider containerization.
- **Python Execution Hardening**: Validate inputs, restrict file system access.
- **Input Validation**: Add server-side input validation and rate limiting.

---

## Future Improvements

- [ ] County-level data drill-down
- [ ] Multi-year trend analysis
- [ ] Additional disability type comparisons
- [ ] Database integration for caching Census data
- [ ] User authentication
- [ ] Docker containerization
- [ ] CI/CD pipeline
- [ ] Production-grade security hardening
- [ ] WebSocket streaming for real-time tool execution updates

---

## License

This project is a learning prototype and is provided as-is.
