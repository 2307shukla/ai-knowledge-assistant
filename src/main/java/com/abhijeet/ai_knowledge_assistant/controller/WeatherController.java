package com.abhijeet.ai_knowledge_assistant.controller;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Current weather and a three-day forecast. Always answers plain text and never repeats the
 * caller's input or an internal error, so nothing sent here can run as markup in a browser.
 */
@RestController
public class WeatherController {

    private static final Logger log = LoggerFactory.getLogger(WeatherController.class);

    private static final Pattern CITY = Pattern.compile("[\\p{L}\\p{M}0-9 .,'-]{1,60}");

    private final RestClient http = RestClient.create();

    @GetMapping("/api/weather")
    @SuppressWarnings("unchecked")
    public ResponseEntity<String> weather(@RequestParam(defaultValue = "Prayagraj") String city) {
        if (!CITY.matcher(city).matches()) {
            return text(HttpStatus.BAD_REQUEST, "That does not look like a city name.");
        }
        try {
            Map<String, Object> geo = http.get()
                    .uri("https://geocoding-api.open-meteo.com/v1/search?name={city}&count=1&language=en&format=json", city)
                    .retrieve().body(Map.class);

            List<Map<String, Object>> results = (List<Map<String, Object>>) geo.get("results");
            if (results == null || results.isEmpty()) {
                return text(HttpStatus.OK, "City not found.");
            }

            Map<String, Object> place = results.get(0);
            double lat = ((Number) place.get("latitude")).doubleValue();
            double lon = ((Number) place.get("longitude")).doubleValue();
            String name = (String) place.get("name");
            String country = (String) place.get("country");

            Map<String, Object> weather = http.get()
                    .uri("https://api.open-meteo.com/v1/forecast?latitude={lat}&longitude={lon}"
                            + "&current=temperature_2m,relative_humidity_2m,wind_speed_10m,weather_code"
                            + "&daily=temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=3", lat, lon)
                    .retrieve().body(Map.class);

            Map<String, Object> current = (Map<String, Object>) weather.get("current");
            StringBuilder sb = new StringBuilder(String.format(Locale.ROOT,
                    "%s, %s: %.1f C, humidity %.0f%%, wind %.1f km/h%n%nForecast:%n",
                    name, country == null ? "" : country,
                    ((Number) current.get("temperature_2m")).doubleValue(),
                    ((Number) current.get("relative_humidity_2m")).doubleValue(),
                    ((Number) current.get("wind_speed_10m")).doubleValue()));

            Map<String, Object> daily = (Map<String, Object>) weather.get("daily");
            List<String> times = new ArrayList<>((List<String>) daily.get("time"));
            List<Number> max = (List<Number>) daily.get("temperature_2m_max");
            List<Number> min = (List<Number>) daily.get("temperature_2m_min");
            for (int i = 0; i < Math.min(3, times.size()); i++) {
                sb.append(String.format(Locale.ROOT, "%s: max %.1f C / min %.1f C%n",
                        times.get(i), max.get(i).doubleValue(), min.get(i).doubleValue()));
            }
            return text(HttpStatus.OK, sb.toString());
        } catch (RuntimeException e) {
            log.warn("Weather lookup failed: {}", e.getClass().getSimpleName());
            return text(HttpStatus.BAD_GATEWAY, "Weather is not available right now.");
        }
    }

    private static ResponseEntity<String> text(HttpStatus status, String body) {
        return ResponseEntity.status(status)
                .contentType(MediaType.parseMediaType("text/plain; charset=UTF-8"))
                .body(body);
    }
}
