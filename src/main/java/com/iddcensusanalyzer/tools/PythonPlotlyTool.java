package com.iddcensusanalyzer.tools;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.iddcensusanalyzer.service.PythonExecutionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

/**
 * Spring AI Tool that generates interactive Plotly HTML visualizations
 * from raw Census JSON data.
 *
 * Delegates the actual Python execution to PythonExecutionService,
 * which invokes plotter.py in a local Python virtual environment.
 *
 * DESIGN NOTE: The generated HTML (~20KB) is stored in the HTTP Request Attributes instead
 * of being returned through Gemini's tool result. This avoids SocketTimeoutException
 * when Vertex AI's REST transport tries to serialize the large HTML payload.
 * The controller retrieves the HTML via {@link #consumeLastHtml()} after the
 * LLM call completes and injects it directly into the response.
 *
 * NOTE: Tool results are wrapped in a JSON object because Spring AI's Vertex AI
 * jsonToStruct() requires tool results to be JSON objects (maps).
 */
@Component
public class PythonPlotlyTool {

    private static final Logger log = LoggerFactory.getLogger(PythonPlotlyTool.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /**
     * Request attribute key for storing the generated HTML.
     */
    private static final String PLOTLY_HTML_ATTR = "plotlyHtml";

    private final PythonExecutionService pythonExecutionService;

    public PythonPlotlyTool(PythonExecutionService pythonExecutionService) {
        this.pythonExecutionService = pythonExecutionService;
        log.info("PythonPlotlyTool initialized");
    }

    /**
     * Retrieves and clears the last generated HTML for the current request.
     * Returns null if no visualization was generated during this request.
     */
    public static String consumeLastHtml() {
        RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
        if (attrs != null) {
            String html = (String) attrs.getAttribute(PLOTLY_HTML_ATTR, RequestAttributes.SCOPE_REQUEST);
            if (html != null) {
                attrs.removeAttribute(PLOTLY_HTML_ATTR, RequestAttributes.SCOPE_REQUEST);
            }
            return html;
        }
        return null;
    }

    /**
     * Generates interactive Plotly HTML visualizations from raw Census JSON,
     * including a US state choropleth map and a Top 10 states bar chart.
     *
     * The HTML is stored in Request Attributes (not returned to Gemini) to avoid
     * Vertex AI REST transport timeouts with large payloads.
     *
     * @param censusJson Raw Census JSON string (2D array format from the Census API)
     * @return Small JSON confirmation message for Gemini
     */
    @Tool(description = "Generates interactive Plotly HTML visualizations from raw Census JSON, " +
            "including a US state choropleth map and a Top 10 states bar chart. " +
            "Returns a placeholder string. You MUST embed this exact placeholder string " +
            "into your text response wherever you want the visual chart to appear. " +
            "Do NOT include raw HTML in your response.")
    public String generateInteractiveVisuals(
            @ToolParam(description = "Raw Census JSON string from the Census API, formatted as a 2D array " +
                    "where the first row contains headers and remaining rows contain state data")
            String censusJson) {

        log.info("[TOOL:Plotly] >>> Tool invoked by Gemini");
        log.info("[TOOL:Plotly] Input Census JSON size: {} chars", censusJson != null ? censusJson.length() : 0);
        log.info("[TOOL:Plotly] Input preview (first 500 chars): {}",
                censusJson != null ? censusJson.substring(0, Math.min(500, censusJson.length())) : "(null)");
        log.debug("[TOOL:Plotly] FULL input content:\n{}", censusJson);
        long startTime = System.currentTimeMillis();

        try {
            log.info("[TOOL:Plotly] Delegating to PythonExecutionService (plotter.py)");
            String htmlFragment = pythonExecutionService.executePlotter(censusJson);
            long duration = System.currentTimeMillis() - startTime;
            log.info("[TOOL:Plotly] Python execution completed in {}ms", duration);
            log.info("[TOOL:Plotly] HTML output size: {} chars", htmlFragment.length());
            log.debug("[TOOL:Plotly] HTML preview (first 200 chars): {}",
                    htmlFragment.substring(0, Math.min(200, htmlFragment.length())));

            // Store HTML in Request Attributes for the controller to retrieve
            RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
            if (attrs != null) {
                attrs.setAttribute(PLOTLY_HTML_ATTR, htmlFragment, RequestAttributes.SCOPE_REQUEST);
                log.info("[TOOL:Plotly] HTML stored in RequestContext for controller retrieval");
            } else {
                log.warn("[TOOL:Plotly] No RequestContext found, cannot store Plotly HTML!");
            }

            // Return a placeholder instruction to Gemini (NOT the full HTML)
            String confirmation = toJsonObject("result",
                    "Visualizations generated successfully. You MUST include the exact string " +
                    "[%%PLOTLY_CHART%%] in your response exactly where you want the graph to appear.");
            log.info("[TOOL:Plotly] <<< Returning placeholder instruction to Gemini ({} chars)", confirmation.length());
            return confirmation;

        } catch (Exception e) {
            long duration = System.currentTimeMillis() - startTime;
            String errorMsg = String.format(
                    "Plotly visualization generation failed after %dms: %s. " +
                    "Verify the Python venv (.idd_census_analyzer_venv) is set up " +
                    "and dependencies (pandas, plotly) are installed.",
                    duration, e.getMessage());
            log.error("[TOOL:Plotly] !!! Visualization generation FAILED after {}ms", duration);
            log.error("[TOOL:Plotly] Exception: {} - {}", e.getClass().getSimpleName(), e.getMessage());
            log.debug("[TOOL:Plotly] Full stack trace:", e);
            return toJsonObject("error", errorMsg);
        }
    }

    /**
     * Wraps a value in a JSON object: {"key": "value"}.
     * Required because Spring AI Vertex AI's jsonToStruct() expects a JSON map.
     */
    private static String toJsonObject(String key, String value) {
        try {
            ObjectNode node = MAPPER.createObjectNode();
            node.put(key, value);
            return MAPPER.writeValueAsString(node);
        } catch (Exception e) {
            return "{\"" + key + "\":\"(data too large to serialize)\"}";
        }
    }
}
