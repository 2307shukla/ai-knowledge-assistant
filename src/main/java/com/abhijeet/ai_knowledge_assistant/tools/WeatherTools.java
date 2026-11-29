package com.abhijeet.ai_knowledge_assistant.tools;

import org.springframework.ai.tool.annotation.Tool;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

@Component
public class WeatherTools {

    private final RestClient http = RestClient.create();

    @Tool(description = "Get the current real-time weather for a city by name, e.g. 'Prayagraj'. Returns temperature, conditions and wind.")
    public String getCurrentWeather(String cityName) {
        try {
            Map geo = http.get()
                    .uri("https://geocoding-api.open-meteo.com/v1/search?name={city}&count=1&language=en&format=json",
                            cityName)
                    .retrieve()
                    .body(Map.class);

            List<Map<String, Object>> results = (List<Map<String, Object>>) geo.get("results");
            if (results == null || results.isEmpty()) {
                return "I could not find a place called " + cityName + ".";
            }
            Map<String, Object> place = results.get(0);
            double lat = ((Number) place.get("latitude")).doubleValue();
            double lon = ((Number) place.get("longitude")).doubleValue();
            String resolvedName = (String) place.get("name");

            Map weather = http.get()
                    .uri("https://api.open-meteo.com/v1/forecast?latitude={lat}&longitude={lon}&current=temperature_2m,relative_humidity_2m,wind_speed_10m,weather_code",
                            lat, lon)
                    .retrieve()
                    .body(Map.class);

            Map<String, Object> current = (Map<String, Object>) weather.get("current");
            double temp = ((Number) current.get("temperature_2m")).doubleValue();
            double humidity = ((Number) current.get("relative_humidity_2m")).doubleValue();
            double wind = ((Number) current.get("wind_speed_10m")).doubleValue();
            int code = ((Number) current.get("weather_code")).intValue();

            return String.format(
                    "%s right now: %.1f C, %s, humidity %.0f%%, wind %.1f km/h.",
                    resolvedName, temp, describe(code), humidity, wind);
        } catch (Exception e) {
            return "Weather lookup failed: " + e.getMessage();
        }
    }

    private String describe(int code) {
        if (code == 0) return "clear sky";
        if (code <= 3) return "partly cloudy";
        if (code <= 48) return "foggy";
        if (code <= 57) return "drizzle";
        if (code <= 67) return "rain";
        if (code <= 77) return "snow";
        if (code <= 82) return "rain showers";
        if (code <= 86) return "snow showers";
        return "thunderstorm";
    }
}