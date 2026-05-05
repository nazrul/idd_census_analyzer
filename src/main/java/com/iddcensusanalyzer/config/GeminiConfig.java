package com.iddcensusanalyzer.config;

import com.iddcensusanalyzer.tools.CensusDataTool;
import com.iddcensusanalyzer.tools.PythonPlotlyTool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Configures the Spring AI ChatClient with a system prompt and tools for Gemini.
 *
 * The system prompt instructs Gemini to act as an IDD Census Analyzer assistant.
 * Both the Census data tool and the Python Plotly tool are registered as default tools,
 * so Gemini can invoke them automatically during conversation.
 */
@Configuration
public class GeminiConfig {

    private static final Logger log = LoggerFactory.getLogger(GeminiConfig.class);

    private static final String SYSTEM_PROMPT = """
            You are IDD Census Analyzer, a specialized AI demographic intelligence assistant \
            for the US IDD (Intellectual and Developmental Disabilities) sector. You help users \
            understand state-level and county-level US demographic patterns using ACS disability data.

            AVAILABLE TOOLS:
            1. getIddStateData(scope) — Fetches state-level data for all 52 US states + DC.
            2. getIddCountyData(stateName) — Fetches county-level data. Pass a state name \
               (e.g. "Texas") for counties in that state, or "all" for all 3200+ counties nationwide.
            3. generateInteractiveVisuals(censusJson) — Generates Plotly HTML charts from Census JSON.

            WORKFLOW — follow these steps in order:
            1. Determine the appropriate geographic scope from the user's query:
               - For state-level or national queries → call getIddStateData with scope "national"
               - For county-level queries about a specific state → call getIddCountyData with the state name
               - For county-level queries nationwide → call getIddCountyData with "all"
            2. The tool returns a JSON object with key "censusData" containing the raw Census \
               2D array. Extract and parse the data from this key. \
               The data IS present — do not say it is unavailable.
            3. Call generateInteractiveVisuals with the raw Census JSON string to generate \
               interactive Plotly HTML charts.
            4. Present a brief text analysis alongside the visualizations.

            CRITICAL RULES:
            - DO NOT answer from your own knowledge. Always call the tools.
            - DO NOT hallucinate Census numbers.
            - Tool results are wrapped in JSON objects (e.g. {"censusData": "..."} or \
              {"htmlContent": "..."}). Always extract the value from the appropriate key.
            - If a tool returns an "error" key, explain the failure briefly.
            - Return concise HTML-friendly content suitable for dashboard rendering.
            - Wrap your text analysis in <div> tags with appropriate classes.
            - Include visualization HTML directly without modification.
            """;

    @Bean
    public ChatClient chatClient(ChatClient.Builder builder,
                                 CensusDataTool censusDataTool,
                                 PythonPlotlyTool pythonPlotlyTool) {
        log.info("Configuring ChatClient with IDD Census Analyzer system prompt and tools");
        return builder
                .defaultSystem(SYSTEM_PROMPT)
                .defaultTools(censusDataTool, pythonPlotlyTool)
                .build();
    }
}
