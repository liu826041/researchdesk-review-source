package com.medevidence.model;

/** 任务中产生的一条结论或事实陈述。 */
public record Claim(
        Long id,
        Long taskId,
        String statement,
        String category,
        String supportStatus   // supported / partial / unsupported
) {
}