package com.abhijeet.ai_knowledge_assistant.controller;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

@RestController
public class WeatherController {

    private final RestClient http = RestClient.create();

    @GetMapping("/api/weather")
    public String weather(@RequestParam(defaultValue = "Prayagraj") String city) {
        try {
            Map geo = http.get()
                    .uri("https://geocoding-api.open-meteo.com/v1/search?name={city}&count=1&language=en&format=json", city)
                    .retrieve().body(Map.class);

            List<Map<String, Object>> results = (List<Map<String, Object>>) geo.get("results");
            if (results == null || results.isEmpty()) return "City not found: " + city;

            Map<String, Object> place = results.get(0);
            double lat = ((Number) place.get("latitude")).doubleValue();
            double lon = ((Number) place.get("longitude")).doubleValue();
            String name = (String) place.get("name");
            String country = (String) place.get("country");

            // Fetch current weather AND 3-day forecast
            Map weather = http.get()
                    .uri("https://api.open-meteo.com/v1/forecast?latitude={lat}&longitude={lon}&current=temperature_2m,relative_humidity_2m,wind_speed_10m,weather_code&daily=temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=3", lat, lon)
                    .retrieve().body(Map.class);

            Map<String, Object> current = (Map<String, Object>) weather.get("current");
            String currentStr = String.format("%s, %s: %.1f C, code=%s, humidity=%.0f%%, wind=%.1f km/h\n",
                    name, country == null ? "" : country,
                    ((Number) current.get("temperature_2m")).doubleValue(),
                    current.get("weather_code"),
                    ((Number) current.get("relative_humidity_2m")).doubleValue(),
                    ((Number) current.get("wind_speed_10m")).doubleValue());

            // Parse 3-day forecast
            Map<String, Object> daily = (Map<String, Object>) weather.get("daily");
            List<String> times = (List<String>) daily.get("time");
            List<Number> maxTemps = (List<Number>) daily.get("temperature_2m_max");
            List<Number> minTemps = (List<Number>) daily.get("temperature_2m_min");

            StringBuilder sb = new StringBuilder(currentStr);
            sb.append("\nForecast:\n");
            for (int i = 0; i < Math.min(3, times.size()); i++) {
                sb.append(String.format("%s: Max %.1f C / Min %.1f C\n", times.get(i), maxTemps.get(i).doubleValue(), minTemps.get(i).doubleValue()));
            }
            return sb.toString();
        } catch (Exception e) {
            return "Weather error: " + e.getMessage();
        }
    }
}