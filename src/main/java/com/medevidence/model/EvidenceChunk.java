package com.medevidence.model;

/** 可被引用的证据片段，来源于某一页文字。 */
public record EvidenceChunk(
        Long id,
        Long paperId,
        int pageNumber,
        String section,
        String text,
        String normalizedText,
        int startOffset,
        int endOffset
) {
}