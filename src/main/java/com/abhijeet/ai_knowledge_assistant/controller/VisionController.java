package com.abhijeet.ai_knowledge_assistant.controller;

import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.content.Media;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MimeTypeUtils;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

@RestController
@RequestMapping("/api/vision")
public class VisionController {

    private final ChatModel chatModel;

    public VisionController(ChatModel chatModel) {
        this.chatModel = chatModel;
    }

    @PostMapping("/analyze")
    public ResponseEntity<?> analyzeImage(@RequestParam("file") MultipartFile file, @RequestParam("prompt") String prompt) {
        try {
            ByteArrayResource resource = new ByteArrayResource(file.getBytes());
            Media media = new Media(MimeTypeUtils.IMAGE_JPEG, resource);
            
            UserMessage message = UserMessage.builder().text(prompt).media(media).build();
            String response = chatModel.call(new Prompt(message)).getResult().getOutput().getText();
            
            return ResponseEntity.ok(response);
        } catch (Exception e) {
            // The provider's message can hold keys or internals: keep it out of the response.
            org.slf4j.LoggerFactory.getLogger(VisionController.class).warn("Image analysis failed: {}",
                    e.getClass().getSimpleName());
            return ResponseEntity.status(com.abhijeet.ai_knowledge_assistant.exception.ErrorMessages.statusFor(e))
                    .body(com.abhijeet.ai_knowledge_assistant.exception.ErrorMessages.forUser(e));
        }
    }
}