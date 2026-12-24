package com.medevidence.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.medevidence.agent.AgentResult;
import com.medevidence.model.*;
import com.medevidence.repository.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.time.LocalDateTime;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 四 Agent 顺序编排：QueryAgent 解析关键词，RetrieveAgent 检索证据，
 * ClaimAgent 生成结论与逐字引文，SemanticAgent 仅在有模型时做语义核验。
 * 约束：严格项目隔离；检索为空即拒答；每个 Agent 最多重试 2 次。
 */
@Service
public class OrchestratorService {

    private static final Logger log = LoggerFactory.getLogger(OrchestratorService.class);
    private static final int MAX_RETRY = 2;

    private final ReadingTaskRepository taskRepo;
    private final AgentRunRepository runRepo;
    private final ClaimRepository claimRepo;
    private final CitationRepository citationRepo;
    private final EvidenceChunkRepository chunkRepo;
    private final PaperRepository paperRepo;
    private final PaperPageRepository pageRepo;
    private final CitationVerifyService verifyService;
    private final LlmGateway llm;
    private final ObjectMapper mapper;
    private final HybridRetriever retriever;

    public OrchestratorService(ReadingTaskRepository taskRepo,
                               AgentRunRepository runRepo,
                               ClaimRepository claimRepo,
                               CitationRepository citationRepo,
                               EvidenceChunkRepository chunkRepo,
                               PaperRepository paperRepo,
                               PaperPageRepository pageRepo,
                               CitationVerifyService verifyService,
                               LlmGateway llm,
                               ObjectMapper mapper,
                               HybridRetriever retriever) {
        this.taskRepo = taskRepo;
        this.runRepo = runRepo;
        this.claimRepo = claimRepo;
        this.citationRepo = citationRepo;
        this.chunkRepo = chunkRepo;
        this.paperRepo = paperRepo;
        this.pageRepo = pageRepo;
        this.verifyService = verifyService;
        this.llm = llm;
        this.mapper = mapper;
        this.retriever = retriever;
    }

    /**
     * 执行一次阅读任务。任务必须已经落库。
     */
    @Transactional
    public ReadingTask run(long taskId) {
        ReadingTask task = taskRepo.findById(taskId)
                .orElseThrow(() -> new IllegalArgumentException("task 不存在: " + taskId));

        taskRepo.markStarted(taskId);

        try {
            // Step 1: QueryAgent —— 关键词提取
            String keywords = runStep(taskId, "QueryAgent", 1,
                    () -> extractKeywords(task.question()));

            // Step 2: RetrieveAgent —— BM25 检索（带别名扩展 + scope 感知）
            List<EvidenceChunk> chunks = new ArrayList<>();
            runStep(taskId, "RetrieveAgent", 2, () -> {
                List<Long> scopePaperIds = parseLongList(task.selectedPaperIdsJson());
                var result = retriever.search(task.projectId(), keywords, scopePaperIds, 50);
                chunks.addAll(result.chunks());
                return result.mode() + " 检索命中 " + chunks.size() + " 条证据"
                        + "（query=\"" + keywords + "\", 指定文献范围: "
                        + scopePaperIds.size() + " 篇）";
            });

            // 无证据拒答：直接终止
            if (chunks.isEmpty()) {
                String msg = "在当前项目文献中未检索到任何相关证据，无法回答。请尝试上传更多文献或更换关键词。";
                taskRepo.updateStatus(taskId, "failed", "no-evidence: " + msg);
                taskRepo.markFinished(taskId, "failed");
                appendRun(taskId, "NoEvidence", 3, "succeeded", msg, null);
                return taskRepo.findById(taskId).orElse(task);
            }

            // Step 3: ClaimAgent —— 生成 claims + citations
            runStep(taskId, "ClaimAgent", 3, () -> {
                List<ClaimBundle> bundles = generateClaims(task.projectId(), task.question(), chunks);
                int citationCount = 0;
                for (ClaimBundle b : bundles) {
                    Claim saved = claimRepo.save(new Claim(null, taskId, b.statement(), b.category(), b.supportStatus()));
                    for (var c : b.citations()) {
                        var r = verifyService.verify(task.projectId(), c.paperId(), c.pageNumber(), c.exactQuote());
                        String verifyStatus = r.status() == CitationVerifyService.VerifyStatus.CONFIRMED
                                ? "verified" : "failed";
                        citationRepo.insert(saved.id(), r.chunkId(), c.paperId(), c.pageNumber(),
                                c.exactQuote(), verifyStatus, r.message());
                        citationCount++;
                    }
                }
                return "生成 " + bundles.size() + " 条 claim，落库 " + citationCount + " 条 citation";
            });

            // Step 4: SemanticAgent —— 仅在模型可用时运行
            if (llm.isConfigured()) {
                runStep(taskId, "SemanticAgent", 4, () -> {
                    List<Claim> claims = claimRepo.findByTaskId(taskId);
                    semanticVerify(taskId, task.projectId(), claims);
                    return "语义核验完成，support_status 已更新";
                });
            } else {
                appendRun(taskId, "SemanticAgent", 4, "skipped",
                        "未配置 LLM 密钥，跳过语义核验；support_status 保持本地默认值",
                        null);
            }

            taskRepo.markFinished(taskId, "succeeded");
            return taskRepo.findById(taskId).orElse(task);

        } catch (Exception e) {
            log.error("任务执行失败", e);
            taskRepo.updateStatus(taskId, "failed", e.getMessage());
            taskRepo.markFinished(taskId, "failed");
            appendRun(taskId, "Orchestrator", 99, "failed", null, e.getMessage());
            return taskRepo.findById(taskId).orElse(task);
        }
    }

    // ========== 通用步骤执行器（带重试） ==========
    private String runStep(long taskId, String agentName, int order, StepAction action) {
        AgentRun run = appendRun(taskId, agentName, order, "running", null, null);
        LocalDateTime started = LocalDateTime.now();
        run = new AgentRun(run.id(), run.taskId(), run.agentName(), run.stepOrder(),
                "running", run.inputSummary(), null, null, run.retryCount(),
                started, null);

        int attempts = 0;
        Exception lastError = null;
        while (attempts <= MAX_RETRY) {
            try {
                String output = action.execute();
                run = new AgentRun(run.id(), run.taskId(), run.agentName(), run.stepOrder(),
                        "succeeded", run.inputSummary(), truncate(output, 4000), null,
                        attempts, run.startedAt(), LocalDateTime.now());
                runRepo.save(run);
                return output;
            } catch (Exception e) {
                lastError = e;
                attempts++;
                if (attempts <= MAX_RETRY) {
                    log.warn("Agent {} 第 {} 次失败，重试中: {}", agentName, attempts, e.getMessage());
                }
            }
        }
        // 全部失败
        run = new AgentRun(run.id(), run.taskId(), run.agentName(), run.stepOrder(),
                "failed", run.inputSummary(), null,
                truncate(lastError == null ? "unknown error" : lastError.getMessage(), 2000),
                attempts, run.startedAt(), LocalDateTime.now());
        runRepo.save(run);
        throw new RuntimeException(agentName + " 执行失败: " + (lastError == null ? "" : lastError.getMessage()), lastError);
    }

    private AgentRun appendRun(long taskId, String agentName, int order, String status,
                               String output, String error) {
        AgentRun run = new AgentRun(null, taskId, agentName, order, status,
                null, output, error, 0,
                LocalDateTime.now(), status.equals("running") ? null : LocalDateTime.now());
        return runRepo.save(run);
    }

    // ========== QueryAgent 实现 ==========
    String extractKeywords(String question) {
        if (question == null) return "";
        // 简单分词：中文单字 + 英文单词，剔除常见停用词
        String[] stop = {"的","了","和","与","或","在","是","对","于","及","等","其中","为","及其"};
        Set<String> stops = new HashSet<>(Arrays.asList(stop));
        StringBuilder sb = new StringBuilder();
        // 英文/数字部分
        Matcher en = Pattern.compile("[A-Za-z][A-Za-z0-9\\-]*").matcher(question);
        while (en.find()) {
            String w = en.group().toLowerCase();
            if (w.length() >= 3 && !stops.contains(w)) sb.append(w).append(' ');
        }
        // 中文按 2-gram 切片
        String cn = question.replaceAll("[^\\u4e00-\\u9fa5]+", "");
        for (int i = 0; i + 2 <= cn.length(); i++) {
            String bi = cn.substring(i, i + 2);
            if (!stops.contains(bi)) sb.append(bi).append(' ');
        }
        String out = sb.toString().trim();
        return out.isEmpty() ? question : out;
    }

    // ========== ClaimAgent 实现 ==========
    /**
     * 无 LLM 时使用模板化策略：把每个 chunk 的第一句话作为 claim，
     * exactQuote 即该句原文（严格保留小数点、正负号、比较符）。
     */
    List<ClaimBundle> generateClaims(long projectId, String question, List<EvidenceChunk> chunks) {
        List<ClaimBundle> out = new ArrayList<>();
        int limit = Math.min(chunks.size(), 12);
        for (int i = 0; i < limit; i++) {
            EvidenceChunk c = chunks.get(i);
            Paper p = paperRepo.findById(c.paperId());
            if (p == null || p.projectId() != projectId) continue; // 再次隔离

            String firstSentence = firstSentence(c.text());
            if (firstSentence.length() < 6) continue;

            List<CitationPoint> cites = new ArrayList<>();
            cites.add(new CitationPoint(c.paperId(), c.pageNumber(), firstSentence));
            out.add(new ClaimBundle(
                    "根据「" + p.title() + "」第 " + c.pageNumber() + " 页：" + firstSentence,
                    inferCategory(firstSentence),
                    "unsupported", // 本地模式默认 unsupported，待 SemanticAgent 运行
                    cites
            ));
        }
        return out;
    }

    /** 取第一句话，严格保留原文标点。 */
    private String firstSentence(String text) {
        if (text == null) return "";
        String t = text.trim();
        int end = t.length();
        // 找第一个句号/问号/感叹号/换行（中文英文都算），但跳过小数点如 3.14、-2.5、p<0.05
        Matcher m = Pattern.compile("[。！？\\n!?]").matcher(t);
        while (m.find()) {
            int pos = m.start();
            char prev = pos > 0 ? t.charAt(pos - 1) : 0;
            // 小数点或数字比较符上下文跳过
            if (prev == '.' && pos > 0 && Character.isDigit(t.charAt(pos - 2 < 0 ? 0 : pos - 2))) {
                continue;
            }
            end = pos + 1;
            break;
        }
        return t.substring(0, Math.min(end, 400)).trim();
    }

    private String inferCategory(String sentence) {
        String s = sentence.toLowerCase();
        if (s.contains("rate") || s.contains("发生率") || s.contains("%")) return "frequency";
        if (s.contains("risk") || s.contains("风险") || s.contains("or") || s.contains("hr")) return "association";
        if (s.contains("treat") || s.contains("治疗") || s.contains("疗效")) return "treatment";
        if (s.contains("diagnos") || s.contains("诊断")) return "diagnosis";
        return "observation";
    }

    // ========== SemanticAgent 实现 ==========
    void semanticVerify(long taskId, long projectId, List<Claim> claims) throws IOException, InterruptedException {
        for (Claim claim : claims) {
            List<Citation> cites = citationRepo.findByClaimId(claim.id());
            if (cites.isEmpty()) continue;
            // 把引文上下文拼进 prompt
            StringBuilder evidence = new StringBuilder();
            for (Citation c : cites) {
                PaperPage page = pageRepo.findByPaperAndPage(c.paperId(), c.pageNumber());
                evidence.append("--- Paper ").append(c.paperId()).append(" page ")
                        .append(c.pageNumber()).append(" ---\n");
                evidence.append(c.exactQuote()).append("\n");
                if (page != null && page.text() != null) {
                    evidence.append("[上下文摘要] ")
                            .append(page.text().length() > 800 ? page.text().substring(0, 800) : page.text())
                            .append("\n");
                }
            }

            String system = "你是一名医学文献证据核查专家。判断给定 claim 是否被引文支持。" +
                    "输出严格 JSON：{\"support\": \"supported\"|\"partial\"|\"unsupported\", \"reason\": \"...\"}";
            String user = "Claim: " + claim.statement() + "\n\nEvidence:\n" + evidence;
            String raw = llm.chat(system, user);
            JsonNode node = mapper.readTree(extractJson(raw));
            String support = node.path("support").asText("unsupported");
            if (!Set.of("supported", "partial", "unsupported").contains(support)) support = "unsupported";
            String reason = truncate(node.path("reason").asText(""), 500);

            claimRepo.save(new Claim(claim.id(), claim.taskId(), claim.statement(),
                    claim.category(), support));
            runRepo.save(new AgentRun(null, taskId, "SemanticAgent@Claim#" + claim.id(), 0,
                    "succeeded", null, "claim=" + claim.id() + " support=" + support + " reason=" + reason,
                    null, 0, LocalDateTime.now(), LocalDateTime.now()));
        }
    }

    private String extractJson(String raw) {
        if (raw == null) return "{}";
        int start = raw.indexOf('{');
        int end = raw.lastIndexOf('}');
        if (start >= 0 && end > start) return raw.substring(start, end + 1);
        return raw;
    }

    /** 解析 task.selectedPaperIdsJson 为文献 ID 列表，空/非法返回空列表 */
    private List<Long> parseLongList(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            JsonNode node = mapper.readTree(json);
            if (!node.isArray()) return List.of();
            List<Long> res = new ArrayList<>();
            node.forEach(n -> {
                if (n.isNumber()) res.add(n.asLong());
                else if (n.isTextual()) {
                    try { res.add(Long.parseLong(n.asText())); } catch (NumberFormatException ignored) {}
                }
            });
            return res;
        } catch (JsonProcessingException e) {
            log.warn("解析 selectedPaperIdsJson 失败: {}", e.getMessage());
            return List.of();
        }
    }

    private String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() <= max ? s : s.substring(0, max);
    }

    @FunctionalInterface
    private interface StepAction {
        String execute() throws Exception;
    }

    /** 内部值对象：claim + 其精确引文点列表。 */
    public record ClaimBundle(String statement, String category, String supportStatus, List<CitationPoint> citations) {}
    public record CitationPoint(long paperId, int pageNumber, String exactQuote) {}
}
