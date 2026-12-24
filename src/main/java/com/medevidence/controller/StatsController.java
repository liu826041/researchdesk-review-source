package com.medevidence.controller;

import com.medevidence.service.StatsExtractService;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 统计结果核读接口：
 * GET  /api/stats/extract?paperIds=1,2,3        指定论文
 * GET  /api/stats/extract?projectId=5           项目下全部论文
 * 结果里每一条 hit 都包含原文 snippet、页码，便于前端一键回跳 EvidencePanel。
 */
@RestController
@RequestMapping("/api/stats")
public class StatsController {

    private final StatsExtractService svc;

    public StatsController(StatsExtractService svc) {
        this.svc = svc;
    }

    @GetMapping("/extract")
    public Map<String, Object> extract(
            @RequestParam(value = "paperIds", required = false) List<Long> paperIds,
            @RequestParam(value = "projectId", required = false) Long projectId) {
        if (projectId != null) {
            return svc.extractByProject(projectId);
        }
        return svc.extractByPapers(paperIds);
    }
}