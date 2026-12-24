package com.medevidence.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medevidence.model.*;
import com.medevidence.repository.*;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * 统一导出：JSON / CSV / Markdown。
 * 所有导出保留 exactQuote 原文，包括小数点、正负号、比较符。
 */
@Service
public class ExportService {

    private final ObjectMapper mapper;
    private final ClaimRepository claimRepo;
    private final CitationRepository citationRepo;
    private final ReadingTaskRepository taskRepo;
    private final AgentRunRepository runRepo;
    private final PaperRepository paperRepo;

    public ExportService(ObjectMapper mapper,
                         ClaimRepository claimRepo,
                         CitationRepository citationRepo,
                         ReadingTaskRepository taskRepo,
                         AgentRunRepository runRepo,
                         PaperRepository paperRepo) {
        this.mapper = mapper;
        this.claimRepo = claimRepo;
        this.citationRepo = citationRepo;
        this.taskRepo = taskRepo;
        this.runRepo = runRepo;
        this.paperRepo = paperRepo;
    }

    public byte[] export(long taskId, String format) {
        ReadingTask task = taskRepo.findById(taskId)
                .orElseThrow(() -> new IllegalArgumentException("task 不存在: " + taskId));
        return switch (format.toLowerCase()) {
            case "json" -> toJson(task).getBytes(StandardCharsets.UTF_8);
            case "csv" -> toCsv(task).getBytes(StandardCharsets.UTF_8);
            case "md", "markdown" -> toMarkdown(task).getBytes(StandardCharsets.UTF_8);
            default -> throw new IllegalArgumentException("不支持的格式: " + format);
        };
    }

    // ========== JSON ==========
    private String toJson(ReadingTask task) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("task", task);

        List<Map<String, Object>> claimList = new ArrayList<>();
        for (Claim c : claimRepo.findByTaskId(task.id())) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("claim", c);
            m.put("citations", citationRepo.findByClaimId(c.id()));
            claimList.add(m);
        }
        root.put("claims", claimList);
        root.put("runs", runRepo.findByTaskId(task.id()));
        root.put("exportedAt", java.time.LocalDateTime.now().toString());
        try {
            return mapper.writerWithDefaultPrettyPrinter().writeValueAsString(root);
        } catch (JsonProcessingException e) {
            throw new RuntimeException(e);
        }
    }

    // ========== CSV ==========
    private String toCsv(ReadingTask task) {
        StringBuilder sb = new StringBuilder();
        // 所有行以 claim 为粒度展开，citation 逐条摊平（同 claim 多 citation 则 claim 字段重复）
        sb.append("task_id,question,claim_id,claim_statement,claim_category,claim_support,")
                .append("citation_id,paper_id,paper_title,page_number,exact_quote,citation_status,citation_detail\n");
        for (Claim c : claimRepo.findByTaskId(task.id())) {
            List<Citation> cites = citationRepo.findByClaimId(c.id());
            if (cites.isEmpty()) {
                sb.append(csvCell(task.id())).append(',')
                        .append(csvCell(task.question())).append(',')
                        .append(csvCell(c.id())).append(',')
                        .append(csvCell(c.statement())).append(',')
                        .append(csvCell(c.category())).append(',')
                        .append(csvCell(c.supportStatus())).append(',')
                        .append(" , , , , , ").append('\n');
            } else {
                for (Citation ci : cites) {
                    Paper p = paperRepo.findById(ci.paperId());
                    sb.append(csvCell(task.id())).append(',')
                            .append(csvCell(task.question())).append(',')
                            .append(csvCell(c.id())).append(',')
                            .append(csvCell(c.statement())).append(',')
                            .append(csvCell(c.category())).append(',')
                            .append(csvCell(c.supportStatus())).append(',')
                            .append(csvCell(ci.id())).append(',')
                            .append(csvCell(ci.paperId())).append(',')
                            .append(csvCell(p == null ? "" : p.title())).append(',')
                            .append(csvCell(ci.pageNumber())).append(',')
                            .append(csvCell(ci.exactQuote())).append(',')
                            .append(csvCell(ci.verifyStatus())).append(',')
                            .append(csvCell(ci.verifyMessage())).append('\n');
                }
            }
        }
        return sb.toString();
    }

    private String csvCell(Object v) {
        if (v == null) return "";
        String s = v.toString();
        if (s.contains(",") || s.contains("\"") || s.contains("\n")) {
            return "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }

    // ========== Markdown ==========
    private String toMarkdown(ReadingTask task) {
        StringBuilder sb = new StringBuilder();
        sb.append("# 阅读任务报告\n\n");
        sb.append("- 任务 ID: **").append(task.id()).append("**\n");
        sb.append("- 项目 ID: **").append(task.projectId()).append("**\n");
        sb.append("- 状态: **").append(task.status()).append("**\n");
        sb.append("- 问题: ").append(task.question()).append("\n");
        sb.append("- 期望格式: **").append(task.format() == null || task.format().isBlank() ? "narrative" : task.format()).append("**\n\n");

        String fmt = task.format() == null ? "" : task.format().trim().toLowerCase(Locale.ROOT);
        List<Claim> claims = claimRepo.findByTaskId(task.id());

        switch (fmt) {
            case "table" -> appendTableSection(sb, claims);
            case "narrative" -> appendNarrativeSection(sb, claims);
            case "both" -> {
                appendTableSection(sb, claims);
                sb.append("\n---\n\n");
                appendNarrativeSection(sb, claims);
            }
            default -> {
                // null / 空 / 未知值：回退 narrative，兼容历史任务
                appendNarrativeSection(sb, claims);
            }
        }

        sb.append("\n## Agent 执行轨迹\n\n");
        sb.append("| Order | Agent | Status | Output (truncated) | Started | Finished |\n");
        sb.append("|---|---|---|---|---|---|\n");
        for (AgentRun r : runRepo.findByTaskId(task.id())) {
            sb.append("| ").append(r.stepOrder()).append(" | ")
                    .append(r.agentName()).append(" | ")
                    .append(r.status()).append(" | ")
                    .append(truncate(r.outputText(), 120)).append(" | ")
                    .append(r.startedAt()).append(" | ")
                    .append(r.finishedAt()).append(" |\n");
        }
        return sb.toString();
    }

    private String truncate(String s, int max) {
        if (s == null) return "";
        return s.length() <= max ? s : s.substring(0, max) + "...";
    }

    private void appendTableSection(StringBuilder sb, List<Claim> claims) {
        sb.append("## Claims（表格视图）\n\n");
        sb.append("| Claim # | Category | Support | Statement | Paper | Page | Quote | Verify |\n");
        sb.append("|---|---|---|---|---|---|---|---|\n");
        int claimIdx = 0;
        for (Claim c : claims) {
            claimIdx++;
            List<Citation> cites = citationRepo.findByClaimId(c.id());
            if (cites.isEmpty()) {
                sb.append("| ").append(claimIdx)
                        .append(" | ").append(mdCell(c.category()))
                        .append(" | ").append(mdCell(c.supportStatus()))
                        .append(" | ").append(mdCell(c.statement()))
                        .append(" | | | | |\n");
            } else {
                for (Citation ci : cites) {
                    Paper p = paperRepo.findById(ci.paperId());
                    sb.append("| ").append(claimIdx)
                            .append(" | ").append(mdCell(c.category()))
                            .append(" | ").append(mdCell(c.supportStatus()))
                            .append(" | ").append(mdCell(c.statement()))
                            .append(" | ").append(mdCell(p == null ? "(unknown)" : p.title()))
                            .append(" | ").append(ci.pageNumber())
                            .append(" | ").append(mdCell(ci.exactQuote()))
                            .append(" | ").append(mdCell(ci.verifyStatus()))
                            .append(" |\n");
                }
            }
        }
        if (claims.isEmpty()) {
            sb.append("| _无 claim_ | | | | | | | |\n");
        }
        sb.append("\n");
    }

    private void appendNarrativeSection(StringBuilder sb, List<Claim> claims) {
        sb.append("## Claims（段落视图）\n\n");
        for (Claim c : claims) {
            sb.append("### [").append(c.category() == null ? "" : c.category()).append("] ")
                    .append(c.statement() == null ? "" : c.statement()).append("  ")
                    .append("*(support: ").append(c.supportStatus() == null ? "" : c.supportStatus()).append(")*\n\n");
            List<Citation> cites = citationRepo.findByClaimId(c.id());
            for (Citation ci : cites) {
                Paper p = paperRepo.findById(ci.paperId());
                sb.append("> ").append(ci.exactQuote() == null ? "" : ci.exactQuote()).append("  \n");
                sb.append("> —— ").append(p == null ? "(unknown paper)" : p.title())
                        .append(", 第 ").append(ci.pageNumber()).append(" 页")
                        .append("  ").append("*").append(ci.verifyStatus() == null ? "" : ci.verifyStatus()).append("*\n\n");
            }
        }
        if (claims.isEmpty()) {
            sb.append("_暂无可展示的 claim。_\n\n");
        }
    }

    /** 转义 Markdown 表格单元格里的 |、换行。 */
    private String mdCell(Object v) {
        if (v == null) return "";
        String s = v.toString();
        return s.replace("|", "\\|").replace("\r\n", " ").replace('\r', ' ').replace('\n', ' ').trim();
    }
}