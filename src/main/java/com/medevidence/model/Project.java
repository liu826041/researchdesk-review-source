package com.medevidence.model;

import java.time.LocalDateTime;

/** 阅读项目，用来隔离不同的文献库。所有文献查询都必须约束 projectId。 */
public record Project(
        Long id,
        String name,
        String description,
        LocalDateTime createdAt
) {
}