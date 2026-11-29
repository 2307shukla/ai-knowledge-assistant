package com.abhijeet.ai_knowledge_assistant.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;

@Controller
public class WebController {
    @GetMapping("/chat.html")
    public String chat() {
        return "forward:/chat.html";
    }
}