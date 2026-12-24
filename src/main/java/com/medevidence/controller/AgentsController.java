package com.medevidence.controller;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medevidence.model.*;
import com.medevidence.repository.*;
import com.medevidence.service.*;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * 多智能体编排入口。
 * POST /api/agents/tasks     创建并执行阅读任务（事务内四 Agent 顺序编排）
 * GET  /api/agents/tasks/{id} 查询任务 + claims + runs
 * GET  /api/agents/tasks/{id}/claims
 * GET  /api/agents/tasks/{id}/runs
 * GET  /api/agents/projects/{projectId}/compare
 * POST /api/agents/compare-by-tasks
 * GET  /api/agents/tasks/{id}/export?format=json|csv|md
 * GET  /api/agents/status    返回 LLM 配置状态
 */
@RestController
@RequestMapping("/api/agents")
public class AgentsController {

    private final OrchestratorService orchestrator;
    private final ReadingTaskRepository taskRepo;
    private final ClaimRepository claimRepo;
    private final AgentRunRepository runRepo;
    private final CitationRepository citationRepo;
    private final PaperRepository paperRepo;
    private final ComparisonService comparison;
    private final ExportService exportService;
    private final LlmGateway llm;
    private final ObjectMapper mapper;

    public AgentsController(OrchestratorService orchestrator,
                            ReadingTaskRepository taskRepo,
                            ClaimRepository claimRepo,
                            AgentRunRepository runRepo,
                            CitationRepository citationRepo,
                            PaperRepository paperRepo,
                            ComparisonService comparison,
                            ExportService exportService,
                            LlmGateway llm,
                            ObjectMapper mapper) {
        this.orchestrator = orchestrator;
        this.taskRepo = taskRepo;
        this.claimRepo = claimRepo;
        this.runRepo = runRepo;
        this.citationRepo = citationRepo;
        this.paperRepo = paperRepo;
        this.comparison = comparison;
        this.exportService = exportService;
        this.llm = llm;
        this.mapper = mapper;
    }

    @GetMapping("/status")
    public Map<String, Object> status() {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("llmConfigured", llm.isConfigured());
        r.put("mode", llm.isConfigured() ? "llm" : "local-retrieve");
        return r;
    }

    /** 创建并执行一次完整阅读任务。Orchestrator.run 内部自带 @Transactional。 */
    @PostMapping(value = "/tasks", produces = "application/json;charset=UTF-8")
    public Map<String, Object> runTask(@Valid @RequestBody CreateTaskRequest req) {
        // 跨项目 scope 校验
        List<Long> selectedPaperIds = req.selectedPaperIds() == null ? List.of() : req.selectedPaperIds();
        for (Long pid : selectedPaperIds) {
            if (pid == null) continue;
            if (!paperRepo.existsInProject(pid, req.projectId())) {
                throw new IllegalArgumentException("paper " + pid + " 不属于项目 " + req.projectId());
            }
        }

        // JSON 序列化可选字段
        String dimsJson = toJson(req.dimensions());
        String paperIdsJson = toJson(selectedPaperIds);

        // 选择运行模式（优先用请求中字段，未传则按 llm 状态自动选择）
        String mode = llm.isConfigured() ? "llm" : "local";
        if (req.mode() != null && !req.mode().isBlank()) mode = req.mode();

        ReadingTask created = taskRepo.save(new ReadingTask(
                null, req.projectId(), req.question(), mode, "queued", null, null, null, null,
                req.population(), dimsJson, req.format(), paperIdsJson));

        orchestrator.run(created.id());
        return getTaskView(created.id());
    }

    /** 列出任务。可按 projectId 过滤。 */
    @GetMapping("/tasks")
    public List<ReadingTask> listTasks(@RequestParam(required = false) Long projectId) {
        if (projectId != null) {
            return taskRepo.findByProjectId(projectId);
        }
        // 全量兜底：用 JdbcTemplate 查
        return taskRepo.findAll();
    }

    @GetMapping("/tasks/{id}")
    public Map<String, Object> getTask(@PathVariable long id) {
        if (!taskRepo.existsById(id)) throw new IllegalArgumentException("task 不存在: " + id);
        return getTaskView(id);
    }

    private Map<String, Object> getTaskView(long id) {
        ReadingTask t = taskRepo.findById(id).orElseThrow();
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("task", t);
        r.put("claims", listClaimsWithCitations(id));
        r.put("runs", runRepo.findByTaskId(id));
        return r;
    }

    private List<Map<String, Object>> listClaimsWithCitations(long taskId) {
        List<Claim> raw = claimRepo.findByTaskId(taskId);
        List<Map<String, Object>> out = new ArrayList<>();
        for (Claim c : raw) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", c.id());
            m.put("taskId", c.taskId());
            m.put("statement", c.statement());
            m.put("claimText", c.statement());
            m.put("category", c.category());
            m.put("supportStatus", c.supportStatus());

            List<Citation> cites = citationRepo.findByClaimId(c.id());
            List<Map<String, Object>> citeOut = new ArrayList<>();
            for (Citation ci : cites) {
                Map<String, Object> cm = new LinkedHashMap<>();
                cm.put("id", ci.id());
                cm.put("claimId", ci.claimId());
                cm.put("chunkId", ci.chunkId());
                cm.put("paperId", ci.paperId());
                cm.put("paperTitle", Optional.ofNullable(paperRepo.findById(ci.paperId())).map(Paper::title).orElse(null));
                cm.put("pageNumber", ci.pageNumber());
                cm.put("exactQuote", ci.exactQuote());
                cm.put("verifyStatus", ci.verifyStatus());
                cm.put("verifyMessage", ci.verifyMessage());
                citeOut.add(cm);
            }
            m.put("citations", citeOut);
            // 兜底：取第一条 citation 填 paperId/pageNumber，兼容只绑定单引用的老 UI
            if (!citeOut.isEmpty()) {
                Map<String, Object> first = citeOut.get(0);
                m.put("paperId", first.get("paperId"));
                m.put("pageNumber", first.get("pageNumber"));
            } else {
                m.put("paperId", null);
                m.put("pageNumber", null);
            }
            out.add(m);
        }
        return out;
    }

    @GetMapping("/tasks/{id}/claims")
    public List<Map<String, Object>> listClaims(@PathVariable long id) {
        return listClaimsWithCitations(id);
    }

    @GetMapping("/tasks/{id}/runs")
    public List<AgentRun> listRuns(@PathVariable long id) {
        return runRepo.findByTaskId(id);
    }

    /** 项目内所有任务 claim 比较。 */
    @GetMapping("/projects/{projectId}/compare")
    public ComparisonResult compareProject(@PathVariable long projectId) {
        List<ComparisonService.ClaimCompareGroup> groups = comparison.compareByProject(projectId);
        long memberTotal = groups.stream().mapToLong(ComparisonService.ClaimCompareGroup::memberCount).sum();
        return new ComparisonResult(groups.size(), (int) memberTotal, groups);
    }

    /** 指定一批 taskId 比较。 */
    @PostMapping("/compare-by-tasks")
    public ComparisonResult compareByTasks(@Valid @RequestBody CompareTasksRequest req) {
        List<ComparisonService.ClaimCompareGroup> groups = comparison.compareByTaskIds(req.taskIds());
        long memberTotal = groups.stream().mapToLong(ComparisonService.ClaimCompareGroup::memberCount).sum();
        return new ComparisonResult(groups.size(), (int) memberTotal, groups);
    }

    @GetMapping("/tasks/{id}/export")
    public ResponseEntity<byte[]> export(@PathVariable long id,
                                          @RequestParam(defaultValue = "json") String format) {
        byte[] data = exportService.export(id, format);
        String fname = "task-" + id + "." + format;
        String mime = switch (format.toLowerCase()) {
            case "csv" -> "text/csv;charset=UTF-8";
            case "md", "markdown" -> "text/markdown;charset=UTF-8";
            default -> "application/json;charset=UTF-8";
        };
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(mime))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + URLEncoder.encode(fname, StandardCharsets.UTF_8) + "\"")
                .body(data);
    }

    private String toJson(Object obj) {
        if (obj == null) return null;
        try {
            return mapper.writeValueAsString(obj);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("JSON 序列化失败: " + e.getMessage(), e);
        }
    }

    // ===== 请求/响应 DTO =====
    public record CreateTaskRequest(
            @NotNull Long projectId,
            @NotBlank @Size(max = 2000) String question,
            String mode,
            String population,
            List<String> dimensions,
            String format,
            List<Long> selectedPaperIds
    ) {
        // 保持向后兼容：只传 projectId + question 也能工作
        public CreateTaskRequest {
            if (dimensions == null) dimensions = List.of();
            if (selectedPaperIds == null) selectedPaperIds = List.of();
        }
    }

    public record CompareTasksRequest(@NotEmpty List<Long> taskIds) {}

    public record ComparisonResult(int groupCount, int claimCount,
                                   List<ComparisonService.ClaimCompareGroup> groups) {}
}