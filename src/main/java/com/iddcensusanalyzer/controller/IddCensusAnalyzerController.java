package com.iddcensusanalyzer.controller;

import com.iddcensusanalyzer.tools.PythonPlotlyTool;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

import jakarta.servlet.http.HttpServletResponse;

/**
 * Main controller for the IDD Census Analyzer dashboard.
 *
 * Endpoints:
 * - GET /       : Renders the main dashboard page
 * - POST /ask   : Processes natural language queries via Gemini + tools, returns HTMX fragment
 * - GET /health : Simple health check
 */
@Controller
public class IddCensusAnalyzerController {

    private static final Logger log = LoggerFactory.getLogger(IddCensusAnalyzerController.class);
    private static final Parser MD_PARSER = Parser.builder().build();
    private static final HtmlRenderer MD_RENDERER = HtmlRenderer.builder().build();

    private final ChatClient chatClient;

    public IddCensusAnalyzerController(ChatClient chatClient) {
        this.chatClient = chatClient;
    }

    /**
     * Renders the main dashboard page.
     */
    @GetMapping("/")
    public String index() {
        return "index";
    }

    /**
     * Processes a natural language query through Gemini with tool calling.
     *
     * HTMX sends the form data here, and this endpoint returns an HTML fragment
     * that HTMX swaps into the result container on the dashboard.
     *
     * SECURITY NOTE: For production, the HTML output from Gemini and tools should be
     * sanitized. This prototype trusts the Plotly HTML output for learning purposes.
     */
    @PostMapping(value = "/ask", produces = MediaType.TEXT_HTML_VALUE)
    @ResponseBody
    public String ask(@RequestParam("query") String query, HttpServletResponse httpResponse) {
        log.info("Received user query: {}", query);
        long startTime = System.currentTimeMillis();

        // Prevent browser caching of responses
        httpResponse.setHeader("Cache-Control", "no-store, no-cache, must-revalidate");
        httpResponse.setHeader("Pragma", "no-cache");

        try {
            if (query == null || query.isBlank()) {
                return buildErrorFragment("Please enter a question about IDD demographics.");
            }

            // Send query to Gemini via ChatClient.
            // Tools (CensusDataTool and PythonPlotlyTool) are registered as defaults
            // in GeminiConfig, so Gemini can invoke them automatically.
            log.info("[PIPELINE] >>> Sending query to Gemini LLM via ChatClient");
            log.debug("[PIPELINE] Query text: {}", query);
            long llmStartTime = System.currentTimeMillis();

            String response = chatClient.prompt()
                    .user(query)
                    .call()
                    .content();

            long llmDuration = System.currentTimeMillis() - llmStartTime;
            long totalDuration = System.currentTimeMillis() - startTime;
            log.info("[PIPELINE] <<< Gemini LLM responded in {}ms (total request: {}ms)", llmDuration, totalDuration);
            log.info("[PIPELINE] LLM response length: {} chars", response != null ? response.length() : 0);
            log.debug("[PIPELINE] LLM response preview: {}",
                    response != null ? response.substring(0, Math.min(500, response.length())) : "(null)");

            long duration = System.currentTimeMillis() - startTime;
            log.info("Query processed successfully in {}ms", duration);

            // Check if the Plotly tool stored HTML during this request
            String plotlyHtml = PythonPlotlyTool.consumeLastHtml();
            if (plotlyHtml != null) {
                log.info("[PIPELINE] Plotly HTML retrieved from RequestAttributes ({} chars)", plotlyHtml.length());
                // Plots ABOVE text analysis
                return buildResultFragment(plotlyHtml, response, duration);
            }

            return buildResultFragment(null, response, duration);

        } catch (Exception e) {
            long duration = System.currentTimeMillis() - startTime;
            log.error("[PIPELINE] !!! Query processing FAILED after {}ms", duration);
            log.error("[PIPELINE] Exception type: {}", e.getClass().getSimpleName());
            log.error("[PIPELINE] Exception message: {}", e.getMessage());
            log.debug("[PIPELINE] Full stack trace:", e);
            return buildErrorFragment(
                    "An error occurred while processing your query: " + e.getMessage() +
                    ". Please check the application logs and verify your configuration.");
        }
    }


    /**
     * Builds the HTML result fragment for HTMX injection.
     * Replaces the generative UI placeholder if Gemini provided it,
     * otherwise falls back to displaying the plot above the text analysis.
     */
    private String buildResultFragment(String plotlyHtml, String textContent, long durationMs) {
        StringBuilder sb = new StringBuilder();
        sb.append(String.format("""
                <div id="result-content" class="animate-fade-in">
                    <div style="display:flex;justify-content:space-between;align-items:center;font-size:13px;color:var(--text-muted);margin-bottom:16px;padding-bottom:12px;border-bottom:1px solid var(--border-light);">
                        <span style="color:#38a169;font-weight:600;">✓ Analysis complete</span>
                        <span>%dms</span>
                    </div>
                """, durationMs));

        // Format Plotly div
        String plotDiv = "";
        if (plotlyHtml != null && !plotlyHtml.isBlank()) {
            plotDiv = "<div style=\"margin-bottom:24px;\">" + plotlyHtml + "</div>\n";
        }

        // Convert Gemini markdown to HTML
        String formattedText = markdownToHtml(textContent);

        // Check for placeholder (commonmark might wrap it in a <p> tag)
        boolean hasPlaceholder = formattedText.contains("[%%PLOTLY_CHART%%]");
        
        if (hasPlaceholder && !plotDiv.isBlank()) {
            // Replace placeholder with the actual Plotly HTML
            formattedText = formattedText.replace("[%%PLOTLY_CHART%%]", plotDiv);
        } else if (!plotDiv.isBlank()) {
            // Fallback: Gemini didn't use the placeholder, so prepend it
            sb.append(plotDiv);
        }

        // Text analysis section
        sb.append(String.format("""
                    <div class="markdown-content" style="background:var(--surface-low);border-radius:8px;padding:24px;border-left:4px solid var(--primary);font-size:14px;line-height:1.6;color:var(--text-primary);">
                        %s
                    </div>
                </div>
                """, formattedText));

        return sb.toString();
    }

    /**
     * Builds an error HTML fragment for HTMX injection.
     */
    private String buildErrorFragment(String errorMessage) {
        return String.format("""
                <div id="result-content" class="animate-fade-in">
                    <div style="background:var(--error-bg);border:1px solid var(--error);border-radius:8px;padding:24px;">
                        <div style="display:flex;align-items:flex-start;gap:12px;">
                            <span class="material-symbols-outlined" style="color:var(--error);flex-shrink:0;">error</span>
                            <div>
                                <h3 style="color:var(--error);font-weight:600;font-size:16px;margin-bottom:4px;">Analysis Error</h3>
                                <p style="color:#6b2020;font-size:14px;">%s</p>
                            </div>
                        </div>
                    </div>
                </div>
                """, errorMessage);
    }

    /**
     * Converts Gemini's markdown response into styled HTML using commonmark-java.
     */
    private static String markdownToHtml(String md) {
        if (md == null || md.isBlank()) return "";
        return MD_RENDERER.render(MD_PARSER.parse(md));
    }
}
