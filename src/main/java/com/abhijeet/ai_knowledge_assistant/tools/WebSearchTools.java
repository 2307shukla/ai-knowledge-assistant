package com.abhijeet.ai_knowledge_assistant.tools;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;

@Component
public class WebSearchTools {

    private final RestClient http = RestClient.create();

    @Tool(description = "Search the web for current events, real-time information, or facts you don't know. Provide a clear search query.")
    public String searchWeb(String query) {
        try {
            String encoded = URLEncoder.encode(query, StandardCharsets.UTF_8);
            String url = "https://api.duckduckgo.com/?q=" + encoded + "&format=json&no_html=1";

            Map response = http.get().uri(url).retrieve().body(Map.class);
            
            if (response != null && response.get("AbstractText") != null && !((String) response.get("AbstractText")).isBlank()) {
                return "Web Search Result: " + response.get("AbstractText");
            }
            
            return "I couldn't find a direct web answer for: " + query;
        } catch (Exception e) {
            return "Web search failed: " + e.getMessage();
        }
    }
}