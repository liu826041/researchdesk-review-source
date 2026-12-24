package com.medevidence.model;

/** 文献某一页的完整原文及其规范化版本。 */
public record PaperPage(
        Long id,
        Long paperId,
        int pageNumber,      // 物理页码，从 1 开始
        String text,
        String normalizedText
) {
}