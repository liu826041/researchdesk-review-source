package com.medevidence.model;

import java.time.LocalDateTime;

/** 一次阅读任务，围绕一个问题进行检索、核验。 */
public record ReadingTask(
        Long id,
        Long projectId,
        String question,
        String mode,
        String status,
        String errorMessage,
        LocalDateTime createdAt,
        LocalDateTime startedAt,
        LocalDateTime finishedAt,
        /** 研究人群（可选，用于证据筛选/Claims 生成时聚焦人群维度） */
        String population,
        /** 比较维度，JSON 数组字符串，如 ["HbA1c","样本量","不良反应"]，可选 */
        String dimensionsJson,
        /** 期望的输出格式，如 table / narrative / both，可选 */
        String format,
        /** 已选文献范围快照，JSON 数组字符串，如 [1,2,3]；可选，空表示项目全量 */
        String selectedPaperIdsJson
) {
    /** 兼容旧查询返回（无新字段）的便捷构造：仅含基础字段。 */
    public ReadingTask(Long id, Long projectId, String question, String mode,
                       String status, String errorMessage,
                       LocalDateTime createdAt, LocalDateTime startedAt, LocalDateTime finishedAt) {
        this(id, projectId, question, mode, status, errorMessage,
                createdAt, startedAt, finishedAt, null, null, null, null);
    }
}