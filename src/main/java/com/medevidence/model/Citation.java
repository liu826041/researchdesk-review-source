package com.medevidence.model;

/** 一条引用记录，带逐字核验状态。 */
public record Citation(
        Long id,
        Long claimId,
        Long chunkId,
        Long paperId,
        int pageNumber,
        String exactQuote,
        String verifyStatus,   // pending / verified / failed
        String verifyMessage
) {
}