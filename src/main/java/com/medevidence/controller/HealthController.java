package com.medevidence.controller;

import com.medevidence.service.LlmGateway;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/** 健康检查端点，绝不回显密钥。 */
@RestController
public class HealthController {

    private final LlmGateway llm;

    public HealthController(LlmGateway llm) {
        this.llm = llm;
    }

    @GetMapping("/api/health")
    public ResponseEntity<Map<String, Object>> health() {
        boolean configured = llm.isConfigured();
        return ResponseEntity.ok(Map.of(
                "status", "UP",
                "app", "medevidence",
                "mode", configured ? "llm" : "local-retrieval-only",
                "modelKeyConfigured", configured
        ));
    }
}
