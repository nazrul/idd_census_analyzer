package com.iddcensusanalyzer;

import com.iddcensusanalyzer.pages.DashboardPage;
import com.microsoft.playwright.*;
import com.microsoft.playwright.junit.Options;
import com.microsoft.playwright.junit.OptionsFactory;
import com.microsoft.playwright.junit.UsePlaywright;
import com.microsoft.playwright.options.FormData;
import com.microsoft.playwright.options.RequestOptions;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Playwright E2E integration tests for the IDD Census Analyzer dashboard.
 *
 * Starts Spring Boot on a random port, opens a headless Chromium browser,
 * and validates the full user flow: submit query -> tool calling -> results.
 *
 * Updated for the Therap-inspired enterprise UI:
 *  - Gold/amber navigation bar (brand-only, no extra links/icons)
 *  - Card-based panels with light steel blue headers
 *  - Action icon buttons (copy, download, share)
 *  - Compact pipeline event pills
 *  - Markdown-to-HTML formatted analysis output
 *
 * Prerequisites:
 *   - vertex-api-key.json in project root
 *   - config/api-keys.yml with Census API key
 *   - Python venv with pandas/plotly installed
 *   - Playwright browsers installed: ./gradlew installPlaywright
 */
@UsePlaywright(IddCensusAnalyzerE2ETest.TestOptions.class)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class IddCensusAnalyzerE2ETest {

    public static class TestOptions implements OptionsFactory {
        @Override
        public Options getOptions() {
            return new Options()
                .setHeadless(true)
                .setContextOptions(new Browser.NewContextOptions()
                    .setPermissions(List.of("clipboard-read", "clipboard-write")));
        }
    }

    @LocalServerPort
    private int port;

    private Page page;
    private DashboardPage dashboardPage;

    @BeforeEach
    void setup(Page page) {
        this.page = page;
        this.dashboardPage = new DashboardPage(page);
    }

    private String baseUrl() {
        return "http://localhost:" + port;
    }

    // =========================================================================
    // TC-01: Dashboard UI Structure and Elements
    // =========================================================================

    @Test
    @DisplayName("TC-01: Dashboard loads with correct initial state, card structure, and footer")
    void dashboardLoadsInitialState() {
        dashboardPage.navigateToDashboard(baseUrl());

        // Basic Info
        assertTrue(dashboardPage.hasTitleContaining("IDD Census Analyzer"));
        assertTrue(dashboardPage.isQueryInputVisible());
        assertTrue(dashboardPage.hasSubmitButton());
        assertTrue(dashboardPage.hasHeader());
        assertEquals("IDD Census Analyzer", dashboardPage.getHeaderText());

        // Navbar should be brand-only
        assertEquals(0, page.locator(".nav-links a").count());
        assertEquals(0, page.locator(".nav-actions").count());

        // Card Panel Structure
        assertTrue(dashboardPage.getCardPanelCount() >= 2);
        assertTrue(dashboardPage.getCardHeaderText(0).contains("Ask About US IDD Demographics"));

        // Initial Empty State
        String containerHtml = page.locator("#result-container").innerHTML();
        assertTrue(containerHtml.contains("Ready to analyze"));
        assertFalse(dashboardPage.hasResultContent());

        // Footer Content
        assertTrue(dashboardPage.hasFooter());
        String footerText = dashboardPage.getFooterText();
        assertTrue(footerText.contains("Census Bureau"));
        assertTrue(footerText.contains("Gemini"));
        assertTrue(footerText.contains("Plotly"));
    }

    // =========================================================================
    // TC-02: Full Query Flow, Markdown, Charts, and Action Buttons
    // =========================================================================

    @Test
    @DisplayName("TC-02: Full query flow produces formatted results, charts, and enables action buttons")
    void fullQueryFlowAndFeatures() {
        dashboardPage.navigateToDashboard(baseUrl());
        dashboardPage.submitQuery("Show me the national IDD demographic distribution");
        dashboardPage.waitForResult();

        assertTrue(dashboardPage.hasResultContent());
        String resultText = dashboardPage.getResultText();
        assertFalse(resultText.isBlank());

        // Markdown-to-HTML Formatted
        String resultHtml = dashboardPage.getResultHtml().toLowerCase();
        boolean hasStructuredHtml = resultHtml.contains("<h2") || resultHtml.contains("<h3") || resultHtml.contains("<h4") ||
                resultHtml.contains("<strong>") || resultHtml.contains("<ul") || resultHtml.contains("<ol") || resultHtml.contains("<p");
        assertTrue(hasStructuredHtml, "Analysis results should contain HTML tags. Got: " + resultHtml);
        assertFalse(resultText.contains("## "), "Rendered text should not contain raw markdown headers");

        // Plotly Charts
        page.waitForSelector(".js-plotly-plot", new Page.WaitForSelectorOptions().setTimeout(10_000));
        assertTrue(dashboardPage.getPlotlyGraphCount() > 0, "At least one Plotly chart should be rendered");

        // Action Buttons Present
        assertEquals(3, dashboardPage.getActionButtonCount());

        // Copy Button Success
        dashboardPage.clickCopyButton();
        page.waitForSelector(".toast-msg", new Page.WaitForSelectorOptions().setTimeout(3_000));
        assertTrue(page.locator(".toast-msg").textContent().toLowerCase().contains("copied"));

        // Share Button Fallback
        dashboardPage.clickShareButton();
        page.waitForSelector(".toast-msg:has-text('copied to clipboard')", new Page.WaitForSelectorOptions().setTimeout(3_000));
        assertTrue(page.locator(".toast-msg").textContent().contains("copied to clipboard"));

        // Download Button File Save
        Download download = page.waitForDownload(() -> dashboardPage.clickDownloadButton());
        assertTrue(download.suggestedFilename().endsWith(".html"));
    }

    // =========================================================================
    // TC-03: Empty Query and Error Handling
    // =========================================================================

    @Test
    @DisplayName("TC-03: Empty query returns styled error fragment via API")
    void emptyQueryErrorHandling() {
        dashboardPage.navigateToDashboard(baseUrl());
        assertTrue(dashboardPage.isQueryInputRequired());

        // Direct POST to bypass HTML5 validation
        APIResponse response = page.request().post(baseUrl() + "/ask",
                RequestOptions.create().setForm(FormData.create().set("query", "   ")));

        assertEquals(200, response.status());
        String body = response.text();
        assertTrue(body.contains("Analysis Error"));
        assertTrue(body.contains("--error")); 
        assertFalse(body.contains("js-plotly-plot"));
    }

    // =========================================================================
    // TC-04: API Endpoints (Health & Caching)
    // =========================================================================

    @Test
    @DisplayName("TC-04: API Endpoints return correct statuses and headers")
    void apiEndpointsBehavior() {
        // Actuator health endpoint
        APIResponse health = page.request().get(baseUrl() + "/actuator/health");
        assertEquals(200, health.status());
        assertTrue(health.text().contains("\"status\":\"UP\""));

        // Ask endpoint caching
        APIResponse ask = page.request().post(baseUrl() + "/ask",
                RequestOptions.create().setForm(FormData.create().set("query", "test")));
        String cacheControl = ask.headers().get("cache-control");
        assertTrue(cacheControl != null && (cacheControl.contains("no-store") || cacheControl.contains("no-cache")));
    }

    // =========================================================================
    // TC-05: Interactive UX (Loading, Suggestion Pills, Empty Guard)
    // =========================================================================

    @Test
    @DisplayName("TC-05: Suggestion pills work and loading states appear")
    void interactiveUxStates() {
        dashboardPage.navigateToDashboard(baseUrl());

        // Action Guard (No Results)
        dashboardPage.clickCopyButton();
        page.waitForSelector(".toast-msg", new Page.WaitForSelectorOptions().setTimeout(3_000));
        assertTrue(page.locator(".toast-msg").textContent().contains("No analysis"));

        // Suggestion Pills
        dashboardPage.clickSuggestion(0);
        assertTrue(dashboardPage.getQueryInputValue().contains("national IDD"));

        // Loading States & Pipeline Events
        page.click("#submit-btn");
        page.waitForSelector("#query-form.htmx-request", new Page.WaitForSelectorOptions().setTimeout(5_000));
        assertTrue(dashboardPage.isSubmitButtonInLoadingState());

        page.waitForSelector(".pipeline-event", new Page.WaitForSelectorOptions().setTimeout(5_000));
        assertTrue(dashboardPage.getPipelineEventCount() > 0);

        dashboardPage.waitForResult();
        assertFalse(dashboardPage.isSubmitButtonInLoadingState());

        // New query clears old results
        page.fill("#query-input", "Compare IDD demographics");
        page.click("#submit-btn");
        page.waitForSelector("#query-form.htmx-request", new Page.WaitForSelectorOptions().setTimeout(5_000));
        assertTrue(page.locator("#result-container").innerHTML().contains("Waiting for results"));

        dashboardPage.waitForResult();
    }
}
