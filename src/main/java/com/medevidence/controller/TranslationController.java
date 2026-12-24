package com.medevidence.controller;

import com.medevidence.model.PaperPage;
import com.medevidence.service.PdfParseService;
import com.medevidence.service.TranslationService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

/**
 * 单页译文接口：
 *   GET  /api/papers/{paperId}/pages/{page}/translate
 * 返回 { zh, source, note }
 * 无密钥或无预置译文时返回 400 JSON error（绝不伪造译文）。
 */
@RestController
@RequestMapping("/api")
public class TranslationController {

    private final PdfParseService pdfParseService;
    private final TranslationService translationService;

    public TranslationController(PdfParseService pdfParseService, TranslationService translationService) {
        this.pdfParseService = pdfParseService;
        this.translationService = translationService;
    }

    @GetMapping("/papers/{paperId}/pages/{page}/translate")
    public ResponseEntity<?> translate(
            @PathVariable long paperId,
            @PathVariable int page) {
        PaperPage pp = pdfParseService.getPage(paperId, page);
        if (pp == null) {
            return ResponseEntity.notFound().build();
        }
        try {
            TranslationService.TranslationResult r =
                    translationService.translatePage(paperId, page, pp.text());
            Map<String, Object> body = new HashMap<>();
            body.put("paperId", paperId);
            body.put("pageNumber", page);
            body.put("zh", r.zh());
            body.put("source", r.source().name());
            body.put("llmAvailable", translationService.isLlmAvailable());
            body.put("note", r.note());
            return ResponseEntity.ok(body);
        } catch (Exception e) {
            Map<String, String> err = new HashMap<>();
            err.put("error", e.getMessage());
            return ResponseEntity.badRequest().body(err);
        }
    }
}