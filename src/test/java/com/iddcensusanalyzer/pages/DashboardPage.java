package com.iddcensusanalyzer.pages;

import com.microsoft.playwright.Locator;
import com.microsoft.playwright.Page;
import com.microsoft.playwright.options.WaitForSelectorState;

/**
 * Page Object Model for the IDD Census Analyzer dashboard.
 * Encapsulates UI interactions for E2E tests.
 *
 * Updated for the Therap-inspired enterprise UI:
 *  - Gold/amber navigation bar with brand-only text
 *  - Card-based panels with light steel blue headers
 *  - Public Sans typography
 *  - Action icon buttons (copy, download, share) in the results header
 *  - Pipeline events panel with compact pill-style indicators
 */
public class DashboardPage {

    private final Page page;

    // --- Selectors ---
    private static final String QUERY_INPUT = "#query-input";
    private static final String SUBMIT_BUTTON = "#submit-btn";
    private static final String RESULT_CONTAINER = "#result-container";
    private static final String RESULT_CONTENT = "#result-content";
    private static final String PLOTLY_GRAPH = ".js-plotly-plot";
    private static final String LOADING_OVERLAY = "#loading-overlay";
    private static final String SUBMIT_BTN_TEXT = ".submit-btn-text";
    private static final String HTMX_INDICATOR = ".htmx-indicator";
    private static final String QUERY_FORM = "#query-form";
    private static final String PIPELINE_EVENTS = "#pipeline-events";

    // Therap-style selectors
    private static final String NAV_BRAND = ".nav-brand";
    private static final String CARD_PANEL = ".card-panel";
    private static final String CARD_HEADER = ".card-header";
    private static final String SUGGESTION_BTN = ".pill-btn";
    private static final String ACTION_ICON_BTN = ".action-icon-btn";
    private static final String BTN_COPY = "#btn-copy";
    private static final String BTN_DOWNLOAD = "#btn-download";
    private static final String BTN_SHARE = "#btn-share";

    public DashboardPage(Page page) {
        this.page = page;
    }

    // --- Navigation ---

    public void navigateToDashboard(String baseUrl) {
        page.navigate(baseUrl);
        page.waitForSelector(QUERY_INPUT, new Page.WaitForSelectorOptions()
                .setState(WaitForSelectorState.VISIBLE));
    }

    // --- Query Submission ---

    public void submitQuery(String query) {
        page.fill(QUERY_INPUT, query);
        page.click(SUBMIT_BUTTON);
    }

    public void waitForResult() {
        page.waitForSelector(RESULT_CONTENT, new Page.WaitForSelectorOptions()
                .setState(WaitForSelectorState.VISIBLE)
                .setTimeout(120_000));
    }

    // --- Result Assertions ---

    public boolean hasPlotlyGraph() {
        return page.locator(RESULT_CONTAINER + " " + PLOTLY_GRAPH).count() > 0;
    }

    public int getPlotlyGraphCount() {
        return page.locator(RESULT_CONTAINER + " " + PLOTLY_GRAPH).count();
    }

    public String getResultText() {
        Locator loc = page.locator(RESULT_CONTENT);
        return loc.count() > 0 ? loc.textContent() : "";
    }

    public String getResultHtml() {
        Locator loc = page.locator(RESULT_CONTAINER);
        return loc.count() > 0 ? loc.innerHTML() : "";
    }

    public boolean hasResultContent() {
        return page.locator(RESULT_CONTENT).count() > 0;
    }

    // --- Title ---

    public boolean hasTitleContaining(String text) {
        return page.title().contains(text);
    }

    // --- Query Input ---

    public String getQueryInputValue() {
        return page.inputValue(QUERY_INPUT);
    }

    public boolean isQueryInputVisible() {
        return page.locator(QUERY_INPUT).isVisible();
    }

    public boolean isQueryInputRequired() {
        String required = page.locator(QUERY_INPUT).getAttribute("required");
        return required != null;
    }

    // --- Suggestion Buttons ---

    /**
     * Clicks the nth suggestion pill button (0-indexed).
     */
    public void clickSuggestion(int index) {
        page.locator(SUGGESTION_BTN).nth(index).click();
    }

    /**
     * Returns the number of suggestion pill buttons.
     */
    public int getSuggestionCount() {
        return page.locator(SUGGESTION_BTN).count();
    }

    /**
     * Gets the text of the nth suggestion pill button.
     */
    public String getSuggestionText(int index) {
        return page.locator(SUGGESTION_BTN).nth(index).textContent().trim();
    }

    // --- Loading State ---

    /**
     * Checks if the loading overlay is currently visible.
     */
    public boolean isLoadingOverlayVisible() {
        String cls = page.locator(LOADING_OVERLAY).getAttribute("class");
        return cls != null && !cls.contains("hidden");
    }

    /**
     * Checks if the submit button is showing the loading spinner (htmx-indicator).
     * During an HTMX request, the form gets the 'htmx-request' class which
     * shows .htmx-indicator and hides .submit-btn-text via CSS.
     */
    public boolean isSubmitButtonInLoadingState() {
        String formClass = page.locator(QUERY_FORM).getAttribute("class");
        return formClass != null && formClass.contains("htmx-request");
    }

    /**
     * Returns the number of pipeline event pills shown during loading.
     */
    public int getPipelineEventCount() {
        return page.locator(PIPELINE_EVENTS + " .pipeline-event").count();
    }

    // --- Error State ---

    /**
     * Checks if the result container shows an error fragment.
     * Updated to match Therap-style error styling (no Tailwind classes).
     */
    public boolean hasErrorContent() {
        String html = getResultHtml();
        return html.contains("Analysis Error");
    }

    /**
     * Gets the error message text from the error fragment.
     * Uses the Therap-style error paragraph (inline styled, not Tailwind class).
     */
    public String getErrorMessage() {
        Locator errorParagraph = page.locator(RESULT_CONTAINER + " p");
        return errorParagraph.count() > 0 ? errorParagraph.last().textContent() : "";
    }

    // --- Structural Checks ---

    public boolean hasSubmitButton() {
        return page.locator(SUBMIT_BUTTON).isVisible();
    }

    /**
     * Checks if the nav brand is visible in the gold navigation bar.
     */
    public boolean hasHeader() {
        return page.locator(NAV_BRAND).isVisible();
    }

    /**
     * Gets the nav brand text (should be "IDD Census Analyzer").
     */
    public String getHeaderText() {
        return page.locator(NAV_BRAND).textContent().trim();
    }

    /**
     * Checks if the page title section (h1) is visible.
     */
    public boolean hasPageTitle() {
        return page.locator("h1").isVisible();
    }

    /**
     * Gets the page title text.
     */
    public String getPageTitleText() {
        return page.locator("h1").textContent().trim();
    }

    public boolean hasFooter() {
        return page.locator("footer").isVisible();
    }

    public String getFooterText() {
        return page.locator("footer").textContent();
    }

    // --- Action Buttons (Copy, Download, Share) ---

    public boolean hasCopyButton() {
        return page.locator(BTN_COPY).isVisible();
    }

    public boolean hasDownloadButton() {
        return page.locator(BTN_DOWNLOAD).isVisible();
    }

    public boolean hasShareButton() {
        return page.locator(BTN_SHARE).isVisible();
    }

    public int getActionButtonCount() {
        return page.locator(ACTION_ICON_BTN).count();
    }

    public void clickCopyButton() {
        page.locator(BTN_COPY).click();
    }

    public void clickDownloadButton() {
        page.locator(BTN_DOWNLOAD).click();
    }

    public void clickShareButton() {
        page.locator(BTN_SHARE).click();
    }

    // --- Card Panel Checks ---

    /**
     * Returns the number of card panels on the page.
     */
    public int getCardPanelCount() {
        return page.locator(CARD_PANEL).count();
    }

    /**
     * Gets the header text of the nth card panel (0-indexed).
     */
    public String getCardHeaderText(int index) {
        return page.locator(CARD_HEADER).nth(index).textContent().trim();
    }
}
