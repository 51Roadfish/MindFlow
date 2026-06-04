package com.mindflow.backend.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Base64;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
public class VisionService {

    private final RestTemplate restTemplate;
    private final String apiKey;
    private final String baseUrl;
    private final String model;

    private static final String PROMPT = "请详细描述这张图片的内容，包括其中出现的文字、图表结构、关键元素和整体含义。"
            + "用中文描述，不超过 300 字。";

    public VisionService(
            RestTemplate restTemplate,
            @Value("${spring.ai.openai.vision.api-key}") String apiKey,
            @Value("${spring.ai.openai.vision.base-url}") String baseUrl,
            @Value("${spring.ai.openai.vision.options.model}") String model) {
        this.restTemplate = restTemplate;
        this.apiKey = apiKey;
        this.baseUrl = baseUrl;
        this.model = model;
    }

    public String describeImage(com.mindflow.backend.domain.Image image) {
        try {
            Path imagePath = Paths.get(image.getStoragePath());
            byte[] imageBytes = Files.readAllBytes(imagePath);

            String mimeType = image.getMimeType();
            String base64Image = Base64.getEncoder().encodeToString(imageBytes);
            String dataUrl = "data:" + mimeType + ";base64," + base64Image;

            Map<String, Object> contentPart1 = Map.of("type", "image_url",
                    "image_url", Map.of("url", dataUrl));
            Map<String, Object> contentPart2 = Map.of("type", "text",
                    "text", PROMPT);

            Map<String, Object> userMessage = Map.of(
                    "role", "user",
                    "content", List.of(contentPart1, contentPart2)
            );

            Map<String, Object> requestBody = Map.of(
                    "model", model,
                    "messages", List.of(userMessage),
                    "max_tokens", 500
            );

            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.setBearerAuth(apiKey);

            HttpEntity<Map<String, Object>> httpEntity = new HttpEntity<>(requestBody, headers);

            log.info("Calling VL model for image id={}", image.getId());
            ResponseEntity<Map> response = restTemplate.postForEntity(
                    baseUrl + "/v1/chat/completions", httpEntity, Map.class);

            Map<String, Object> body = response.getBody();
            if (body != null) {
                List<Map<String, Object>> choices = (List<Map<String, Object>>) body.get("choices");
                if (choices != null && !choices.isEmpty()) {
                    Map<String, Object> message = (Map<String, Object>) choices.get(0).get("message");
                    String description = (String) message.get("content");
                    image.setVlDescription(description);
                    log.info("VL description generated for image id={}: {}",
                            image.getId(),
                            description != null ? description.substring(0, Math.min(100, description.length())) : "null");
                    return description;
                }
            }
        } catch (IOException e) {
            log.error("Failed to read image file for VL: {}", image.getStoragePath(), e);
        } catch (Exception e) {
            log.error("VL model call failed for image id={}: {}", image.getId(), e.getMessage());
        }
        return null;
    }
}
