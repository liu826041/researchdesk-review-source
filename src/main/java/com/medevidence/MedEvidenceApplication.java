package com.medevidence;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * 医据 MedEvidence 启动入口。
 * 纯 Java 单体，分层架构：controller/service/repository/agent/model。
 */
@SpringBootApplication
public class MedEvidenceApplication {
    public static void main(String[] args) {
        SpringApplication.run(MedEvidenceApplication.class, args);
    }
}