package com.medevidence.model;

import java.time.LocalDateTime;

/** 单个 Agent 步骤的运行轨迹，按 task_id + step_order 排列。 */
public record AgentRun(
        Long id,
        Long taskId,
        String agentName,
        int stepOrder,
        String status,   // queued/running/succeeded/failed
        String inputSummary,
        String outputText,
        String errorMessage,
        int retryCount,
        LocalDateTime startedAt,
        LocalDateTime finishedAt
) {
}