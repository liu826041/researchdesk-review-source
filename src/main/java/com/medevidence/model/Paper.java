package com.medevidence.model;

import java.time.LocalDateTime;

/** 上传并解析后的文献元数据。 */
public record Paper(
        Long id,
        Long projectId,
        String title,
        String authors,
        Integer year,
        String originalFilename,
        String storedFilename,
        Long fileSize,
        String mimeType,
        int pageCount,
        String parseStatus,   // queued/running/succeeded/failed
        String parseError,
        LocalDateTime uploadedAt
) {
}