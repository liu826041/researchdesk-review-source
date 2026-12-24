package com.medevidence.model;

import java.util.List;

/**
 * 带 BM25 打分和上下文片段的证据检索结果。
 * 原有 EvidenceChunk 不包含 score，新接口用本 record 表达，
 * 避免破坏既有调用方。
 */
public record ScoredChunk(
        long id,
        long paperId,
        String paperTitle,
        int pageNumber,
        String section,
        String text,
        String normalizedText,
        int startOffset,
        int endOffset,
        /** BM25 归一化分数（0~1 之间）。 */
        double score,
        /** 该 chunk 的词频 map，仅返回命中的 query term -> 出现次数。 */
        java.util.Map<String, Integer> matchedTerms,
        /** 高亮用片段（取命中附近的前后文窗口，默认 120 字符）。 */
        String snippet
) {}