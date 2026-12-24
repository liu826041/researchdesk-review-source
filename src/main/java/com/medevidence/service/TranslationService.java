package com.medevidence.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 页面中英翻译：配置了 LLM 就调用 chat 接口做医学中译；否则回退到
 * /translation-fixtures.json 的预置双语并在 source 字段标记 MANUAL_FIXTURE；
 * 两者都没有则抛异常。
 */
@Service
public class TranslationService {

    private static final Logger log = LoggerFactory.getLogger(TranslationService.class);

    private final LlmGateway llm;
    private final ObjectMapper mapper;

    /** 教学页原文指纹 -> 已核对的中文译文 */
    private final Map<String, String> manualFixtures = new HashMap<>();

    public TranslationService(LlmGateway llm, ObjectMapper mapper) {
        this.llm = llm;
        this.mapper = mapper;
        loadFixtures();
    }

    @SuppressWarnings("unchecked")
    private void loadFixtures() {
        try (InputStream in = new ClassPathResource("translation-fixtures.json").getInputStream()) {
            Map<String, Object> root = mapper.readValue(in,
                    new TypeReference<Map<String, Object>>() {});
            List<Map<String, Object>> items = (List<Map<String, Object>>) root.get("items");
            if (items != null) {
                for (Map<String, Object> it : items) {
                    String fingerprint = (String) it.get("sourceSha256");
                    String zh = (String) it.get("zh");
                    manualFixtures.put(fingerprint, zh);
                }
            }
            log.info("TranslationService 加载预置双语片段 {} 条", manualFixtures.size());
        } catch (IOException e) {
            log.warn("translation-fixtures.json 缺失或解析失败：{}", e.getMessage());
        }
    }

    public boolean isLlmAvailable() { return llm.isConfigured(); }

    /**
     * 翻译指定 paper + page 的原文。
     * @return TranslationResult 带 source 字段：LLM / MANUAL_FIXTURE / NONE
     */
    public TranslationResult translatePage(long paperId, int pageNumber, String sourceText)
            throws IOException, InterruptedException {
        if (sourceText == null || sourceText.isBlank()) {
            throw new IOException("当前页原文为空，无法翻译");
        }

        String normalized = sourceText.trim().replaceAll("\\s+", " ");
        String fingerprint;
        try {
            var sha = java.security.MessageDigest.getInstance("SHA-256");
            fingerprint = java.util.HexFormat.of().formatHex(sha.digest(normalized.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
        String manual = manualFixtures.get(fingerprint);
        if (manual != null) {
            return new TranslationResult(manual, TranslationSource.MANUAL_FIXTURE, "原文与内置教学页完全匹配，显示预置译文");
        }

        // 真实 LLM
        if (llm.isConfigured()) {
            String zh = llm.chat(buildSystemPrompt(), buildUserPrompt(sourceText));
            if (zh != null && !zh.isBlank()) {
                return new TranslationResult(zh, TranslationSource.LLM, null);
            }
        }

        // 都不可用
        throw new IOException("翻译不可用：未配置 LLM（medevidence.llm.base-url / api-key），且该页不在预置双语教学文献列表中。" +
                "请设置环境变量 MEDEVIDENCE_LLM_BASE_URL / MEDEVIDENCE_LLM_API_KEY，或选择内置的肿瘤免疫/食管癌/乳腺癌/肺癌教学场景。");
    }

    /** LLM 系统提示词：医学翻译规则。 */
    private String buildSystemPrompt() {
        return "你是一名医学文献中英互译专家。请将用户提供的英文（或其他外语）医学论文页面逐段译为中文。" +
                "硬性要求：\n" +
                "1) 严格保留所有数字、百分比、小数、单位（mg、g、mL、mmHg、cm、kg 等）；" +
                "2) 保留所有统计缩写（CI、OR、RR、P、p、HR、ICD、FDA、WHO）；" +
                "3) 保留否定词（no、not、without、lack of、absent、neither…nor 等）的否定含义，禁止颠倒；" +
                "4) 医学术语沿用公认译法，如 hypertension=高血压、ACE inhibitor=ACE 抑制剂、HbA1c=糖化血红蛋白；" +
                "5) 不要增加或删除任何原文信息，不要编造结论；" +
                "6) 直接输出译文正文，不要添加『以下是翻译』等提示。";
    }

    private String buildUserPrompt(String sourceText) {
        return "请翻译以下医学论文页面：\n---\n" + sourceText + "\n---";
    }

    public enum TranslationSource { LLM, MANUAL_FIXTURE, NONE }

    public record TranslationResult(String zh, TranslationSource source, String note) {}
}