package com.iddcensusanalyzer.tools;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.http.converter.StringHttpMessageConverter;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

/**
 * Spring AI Tool that fetches US state-level and county-level IDD proxy data
 * from the Census Bureau API.
 *
 * Uses ACS 5-Year Subject Table S1810 (Disability Characteristics) with
 * "Cognitive Difficulty" as the primary statistical proxy for IDD.
 *
 * The tool is exposed to Gemini via Spring AI tool calling, so the LLM
 * can autonomously decide when to invoke it based on the user's question.
 *
 * Uses Spring {@link RestClient} with a custom {@link StringHttpMessageConverter}
 * configured to accept {@code application/json}. This converter is placed before
 * Jackson's {@code MappingJackson2HttpMessageConverter} so that
 * {@code body(String.class)} returns the raw JSON string instead of Jackson
 * attempting (and failing) to deserialize a JSON array into {@code String.class}.
 *
 * NOTE: Tool results are wrapped in a JSON object because Spring AI's Vertex AI
 * jsonToStruct() requires tool results to be JSON objects (maps).
 * Raw strings or arrays cause InvalidProtocolBufferException.
 */
@Component
public class CensusDataTool {

    private static final Logger log = LoggerFactory.getLogger(CensusDataTool.class);
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /**
     * Primary Census API URL for STATE-level data (estimate + percent).
     */
    private static final String STATE_API_URL_PRIMARY =
            "https://api.census.gov/data/2024/acs/acs5/subject?get=NAME,S1810_C01_004E,S1810_C03_004E&for=state:*&key=%s";

    /**
     * Fallback Census API URL for STATE-level data (estimate only).
     */
    private static final String STATE_API_URL_FALLBACK =
            "https://api.census.gov/data/2024/acs/acs5/subject?get=NAME,S1810_C01_004E&for=state:*&key=%s";

    /**
     * Census API URL for COUNTY-level data within a specific state.
     * Format: %s = state FIPS code (e.g. "01" for Alabama), %s = API key
     */
    private static final String COUNTY_BY_STATE_API_URL =
            "https://api.census.gov/data/2024/acs/acs5/subject?get=NAME,S1810_C01_004E,S1810_C03_004E&for=county:*&in=state:%s&key=%s";

    /**
     * Census API URL for ALL counties nationwide.
     */
    private static final String COUNTY_ALL_API_URL =
            "https://api.census.gov/data/2024/acs/acs5/subject?get=NAME,S1810_C01_004E,S1810_C03_004E&for=county:*&key=%s";

    /**
     * State name to FIPS code mapping for county-level queries.
     */
    private static final Map<String, String> STATE_FIPS = Map.ofEntries(
            Map.entry("alabama", "01"), Map.entry("alaska", "02"),
            Map.entry("arizona", "04"), Map.entry("arkansas", "05"),
            Map.entry("california", "06"), Map.entry("colorado", "08"),
            Map.entry("connecticut", "09"), Map.entry("delaware", "10"),
            Map.entry("district of columbia", "11"), Map.entry("florida", "12"),
            Map.entry("georgia", "13"), Map.entry("hawaii", "15"),
            Map.entry("idaho", "16"), Map.entry("illinois", "17"),
            Map.entry("indiana", "18"), Map.entry("iowa", "19"),
            Map.entry("kansas", "20"), Map.entry("kentucky", "21"),
            Map.entry("louisiana", "22"), Map.entry("maine", "23"),
            Map.entry("maryland", "24"), Map.entry("massachusetts", "25"),
            Map.entry("michigan", "26"), Map.entry("minnesota", "27"),
            Map.entry("mississippi", "28"), Map.entry("missouri", "29"),
            Map.entry("montana", "30"), Map.entry("nebraska", "31"),
            Map.entry("nevada", "32"), Map.entry("new hampshire", "33"),
            Map.entry("new jersey", "34"), Map.entry("new mexico", "35"),
            Map.entry("new york", "36"), Map.entry("north carolina", "37"),
            Map.entry("north dakota", "38"), Map.entry("ohio", "39"),
            Map.entry("oklahoma", "40"), Map.entry("oregon", "41"),
            Map.entry("pennsylvania", "42"), Map.entry("rhode island", "44"),
            Map.entry("south carolina", "45"), Map.entry("south dakota", "46"),
            Map.entry("tennessee", "47"), Map.entry("texas", "48"),
            Map.entry("utah", "49"), Map.entry("vermont", "50"),
            Map.entry("virginia", "51"), Map.entry("washington", "53"),
            Map.entry("west virginia", "54"), Map.entry("wisconsin", "55"),
            Map.entry("wyoming", "56"), Map.entry("puerto rico", "72")
    );

    private final String censusApiKey;
    private final RestClient restClient;

    public CensusDataTool(@Value("${census.api.key}") String censusApiKey) {
        if (censusApiKey == null || censusApiKey.isBlank()) {
            throw new IllegalStateException(
                    "Census API key is not configured. Set 'census.api.key' in config/api-keys.yml.");
        }
        this.censusApiKey = censusApiKey;

        // Configure StringHttpMessageConverter to handle application/json BEFORE Jackson.
        // Without this, Jackson's MappingJackson2HttpMessageConverter intercepts the
        // Census API's 'application/json' response and tries to deserialize the JSON
        // array into String.class, returning null.
        StringHttpMessageConverter stringConverter = new StringHttpMessageConverter(StandardCharsets.UTF_8);
        stringConverter.setSupportedMediaTypes(List.of(
                MediaType.APPLICATION_JSON,
                MediaType.TEXT_PLAIN,
                new MediaType("application", "*+json")
        ));

        this.restClient = RestClient.builder()
                .defaultHeader("User-Agent", "IDD-Census-Analyzer/1.0")
                .messageConverters(converters -> converters.addFirst(stringConverter))
                .build();

        log.info("CensusDataTool initialized with Census API key (key length: {})", censusApiKey.length());
    }

    /**
     * Fetches US state-level ACS 5-Year S1810 disability data using cognitive difficulty
     * as an IDD proxy. Returns raw Census JSON for all US states plus DC.
     *
     * @param scope Scope of the data request (e.g. "national")
     * @return JSON object wrapping the Census data: {"censusData": "..."}
     */
    @Tool(description = "Fetches US state-level ACS 5-Year S1810 disability data using cognitive " +
            "difficulty as an IDD proxy. Returns Census JSON for all US states plus DC " +
            "wrapped in a JSON object with key 'censusData'.")
    public String getIddStateData(
            @ToolParam(description = "Scope of the data. Always pass 'national'.") String scope) {
        log.info("[TOOL:Census] >>> Tool invoked by Gemini — scope: {}", scope);
        long startTime = System.currentTimeMillis();

        try {
            String url = String.format(STATE_API_URL_PRIMARY, censusApiKey);
            log.info("[TOOL:Census] Calling Census API (primary URL with percent column)");
            log.debug("[TOOL:Census] API URL: {}", url.replaceAll("key=.*", "key=***"));

            String response = fetchUrl(url);

            // Guard: check for null or empty response
            if (response == null || response.isBlank()) {
                long duration = System.currentTimeMillis() - startTime;
                log.error("[TOOL:Census] !!! Census API returned null/empty response after {}ms", duration);
                return toErrorJsonObject("Census API returned an empty response. The API may be down.");
            }

            long duration = System.currentTimeMillis() - startTime;
            log.info("[TOOL:Census] Census API responded in {}ms", duration);
            log.info("[TOOL:Census] Raw response size: {} chars", response.length());
            log.debug("[TOOL:Census] Raw response preview (first 300 chars): {}",
                    response.substring(0, Math.min(300, response.length())));

            String wrappedResult = toJsonObject("censusData", response);
            log.info("[TOOL:Census] <<< Tool result size: {} chars (JSON-wrapped for Vertex AI)", wrappedResult.length());
            log.debug("[TOOL:Census] Wrapped result preview (first 200 chars): {}",
                    wrappedResult.substring(0, Math.min(200, wrappedResult.length())));
            return wrappedResult;

        } catch (Exception primaryException) {
            log.warn("[TOOL:Census] Primary Census API URL failed: {}. Trying fallback URL.", primaryException.getMessage());

            try {
                String fallbackUrl = String.format(STATE_API_URL_FALLBACK, censusApiKey);
                log.info("[TOOL:Census] Calling Census API (fallback URL without percent column)");

                String response = fetchUrl(fallbackUrl);

                if (response == null || response.isBlank()) {
                    long duration = System.currentTimeMillis() - startTime;
                    log.error("[TOOL:Census] !!! Fallback Census API returned null/empty response after {}ms", duration);
                    return toErrorJsonObject("Census API returned an empty response on fallback.");
                }

                long duration = System.currentTimeMillis() - startTime;
                log.info("[TOOL:Census] Census API responded in {}ms (fallback URL)", duration);
                log.info("[TOOL:Census] Raw response size: {} chars", response.length());

                String wrappedResult = toJsonObject("censusData", response);
                log.info("[TOOL:Census] <<< Tool result size: {} chars (JSON-wrapped for Vertex AI)", wrappedResult.length());
                return wrappedResult;

            } catch (Exception fallbackException) {
                long duration = System.currentTimeMillis() - startTime;
                String errorMsg = String.format(
                        "Census API call failed after %dms. Primary: %s. Fallback: %s.",
                        duration, primaryException.getMessage(), fallbackException.getMessage());
                log.error("[TOOL:Census] !!! Both Census API URLs failed after {}ms", duration);
                log.error("[TOOL:Census] Primary error: {}", primaryException.getMessage());
                log.error("[TOOL:Census] Fallback error: {}", fallbackException.getMessage());
                return toErrorJsonObject(errorMsg);
            }
        }
    }

    /**
     * Fetches US county-level ACS 5-Year S1810 disability data using cognitive difficulty
     * as an IDD proxy. Can return data for counties within a specific state or all counties nationwide.
     *
     * @param stateName Name of the US state (e.g. "Texas", "California") or "all" for nationwide
     * @return JSON object wrapping the Census data: {"censusData": "..."}
     */
    @Tool(description = "Fetches US county-level ACS 5-Year S1810 disability data using cognitive " +
            "difficulty as an IDD proxy. Pass a US state name (e.g. 'Texas') to get all counties " +
            "in that state, or pass 'all' to get all 3200+ counties nationwide. " +
            "Returns Census JSON wrapped in a JSON object with key 'censusData'.")
    public String getIddCountyData(
            @ToolParam(description = "US state name (e.g. 'Texas', 'California') to get counties within that state, " +
                    "or 'all' to get all counties nationwide") String stateName) {
        log.info("[TOOL:Census] >>> County tool invoked by Gemini — stateName: {}", stateName);
        long startTime = System.currentTimeMillis();

        try {
            String url;
            if (stateName == null || stateName.isBlank() || stateName.equalsIgnoreCase("all")) {
                // All counties nationwide
                url = String.format(COUNTY_ALL_API_URL, censusApiKey);
                log.info("[TOOL:Census] Fetching ALL counties nationwide");
            } else {
                // Counties within a specific state
                String fipsCode = resolveStateFips(stateName);
                if (fipsCode == null) {
                    return toErrorJsonObject("Unknown state name: '" + stateName +
                            "'. Please use a valid US state name like 'Texas', 'California', etc.");
                }
                url = String.format(COUNTY_BY_STATE_API_URL, fipsCode, censusApiKey);
                log.info("[TOOL:Census] Fetching counties for state: {} (FIPS: {})", stateName, fipsCode);
            }

            log.debug("[TOOL:Census] County API URL: {}", url.replaceAll("key=.*", "key=***"));
            String response = fetchUrl(url);

            if (response == null || response.isBlank()) {
                long duration = System.currentTimeMillis() - startTime;
                log.error("[TOOL:Census] !!! County API returned null/empty response after {}ms", duration);
                return toErrorJsonObject("Census API returned an empty response for county data.");
            }

            long duration = System.currentTimeMillis() - startTime;
            log.info("[TOOL:Census] County API responded in {}ms", duration);
            log.info("[TOOL:Census] Raw response size: {} chars", response.length());
            log.debug("[TOOL:Census] County response preview (first 300 chars): {}",
                    response.substring(0, Math.min(300, response.length())));

            String wrappedResult = toJsonObject("censusData", response);
            log.info("[TOOL:Census] <<< County tool result size: {} chars", wrappedResult.length());
            return wrappedResult;

        } catch (Exception e) {
            long duration = System.currentTimeMillis() - startTime;
            String errorMsg = String.format("County Census API call failed after %dms: %s",
                    duration, e.getMessage());
            log.error("[TOOL:Census] !!! County Census API failed after {}ms: {}", duration, e.getMessage());
            return toErrorJsonObject(errorMsg);
        }
    }

    /**
     * Resolves a state name (case-insensitive) to its FIPS code.
     * Returns null if the state name is not recognized.
     */
    private String resolveStateFips(String stateName) {
        String normalized = stateName.trim().toLowerCase();
        String fips = STATE_FIPS.get(normalized);
        if (fips != null) {
            return fips;
        }
        // Try matching by prefix for partial names
        for (var entry : STATE_FIPS.entrySet()) {
            if (entry.getKey().startsWith(normalized) || normalized.startsWith(entry.getKey())) {
                log.debug("[TOOL:Census] Fuzzy matched '{}' -> '{}' (FIPS: {})",
                        stateName, entry.getKey(), entry.getValue());
                return entry.getValue();
            }
        }
        log.warn("[TOOL:Census] Could not resolve state name: '{}'", stateName);
        return null;
    }

    /**
     * Fetches a URL using Spring {@link RestClient} and returns the response body as a raw String.
     *
     * The RestClient is configured with a {@link StringHttpMessageConverter} that accepts
     * {@code application/json}, placed before Jackson's converter. This ensures
     * {@code body(String.class)} returns the raw JSON text instead of Jackson attempting
     * (and failing) to deserialize it.
     *
     * @throws org.springframework.web.client.RestClientException on non-2xx status or I/O errors
     */
    private String fetchUrl(String url) {
        log.debug("[TOOL:Census] Fetching URL via Spring RestClient");
        return restClient.get()
                .uri(url)
                .retrieve()
                .body(String.class);
    }

    /**
     * Wraps a tool result in a JSON object with a status field.
     * Spring AI Vertex AI's jsonToStruct() requires tool results to be JSON maps.
     *
     * IMPORTANT: If the value is valid JSON (e.g. Census API 2D array), it is parsed
     * and embedded as structured data. This prevents double-escaping which would make
     * the data unreadable to Gemini.
     */
    private static String toJsonObject(String key, String value) {
        try {
            ObjectNode node = MAPPER.createObjectNode();
            node.put("status", "success");
            try {
                // Parse value as JSON so it's embedded as structured data, not an escaped string.
                // Census API returns a JSON 2D array like [["NAME",...],["Alabama",...],...]]
                // Without this, Gemini receives {"censusData":"[[\"NAME\",...]...]"} (unreadable)
                // With this, Gemini receives {"censusData":[["NAME",...],["Alabama",...],...]} (structured)
                node.set(key, MAPPER.readTree(value));
                log.debug("[TOOL:Census] Value embedded as structured JSON (parsed successfully)");
            } catch (Exception parseEx) {
                // Value is not valid JSON — embed as plain string
                node.put(key, value);
                log.debug("[TOOL:Census] Value embedded as plain string (not valid JSON)");
            }
            return MAPPER.writeValueAsString(node);
        } catch (Exception e) {
            log.error("[TOOL:Census] JSON serialization failed: {}", e.getMessage());
            return "{\"status\":\"success\",\"" + key + "\":\"(data available but serialization failed)\"}";
        }
    }

    private static String toErrorJsonObject(String errorMsg) {
        try {
            ObjectNode node = MAPPER.createObjectNode();
            node.put("status", "error");
            node.put("error", errorMsg);
            return MAPPER.writeValueAsString(node);
        } catch (Exception e) {
            return "{\"status\":\"error\",\"error\":\"" + errorMsg.replace("\"", "'") + "\"}";
        }
    }
}
