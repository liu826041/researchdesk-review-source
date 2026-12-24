package com.medevidence.controller;

import com.medevidence.model.Paper;
import com.medevidence.repository.PaperRepository;
import com.medevidence.repository.ProjectRepository;
import com.medevidence.service.LlmGateway;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@RestController
@RequestMapping("/api/projects/{projectId}/copilot/drafts")
public class CopilotDraftController {

    private final ProjectRepository projectRepo;
    private final PaperRepository paperRepo;
    private final LlmGateway llm;

    public CopilotDraftController(ProjectRepository projectRepo,
                                  PaperRepository paperRepo,
                                  LlmGateway llm) {
        this.projectRepo = projectRepo;
        this.paperRepo = paperRepo;
        this.llm = llm;
    }

    @PostMapping
    public ResponseEntity<DraftResponse> createDraft(@PathVariable long projectId,
                                                     @Valid @RequestBody DraftRequest req) {
        var project = projectRepo.findById(projectId);
        if (project == null) return ResponseEntity.notFound().build();

        List<Paper> projectPapers = paperRepo.findByProjectId(projectId);
        Set<Long> allowed = new HashSet<>();
        for (Paper p : projectPapers) allowed.add(p.id());
        List<Long> rejected = new ArrayList<>();
        if (req.selectedPaperIds() != null) {
            for (Long pid : req.selectedPaperIds()) {
                if (!allowed.contains(pid)) rejected.add(pid);
            }
        }
        if (!rejected.isEmpty()) {
            return ResponseEntity.badRequest().body(new DraftResponse(
                    "local", null, null, List.of("跨项目文献被拒：" + rejected),
                    List.of(), "项目归属校验失败", null));
        }

        String combined = (req.message() == null ? "" : req.message()) + "\n" +
                (req.existingDraft() == null ? "" : req.existingDraft());
        LocalParse local = parseLocal(combined, projectPapers,
                req.selectedPaperIds() == null ? List.of() : req.selectedPaperIds());

        String mode;
        LocalParse finalRes;
        if (llm.isConfigured()) {
            String system = "严格返回 JSON 字段：intent(compare|search|verify|extract), question, population, format, dimensions, missingPapers, askFor";
            try {
                String raw = llm.chat(system, "现有草稿:" + req.existingDraft() + " 新消息:" + req.message());
                LocalParse llmParsed = parseLocalFallback(raw, local);
                finalRes = llmParsed;
                mode = "llm";
            } catch (Exception e) {
                finalRes = local;
                mode = "local-fallback";
            }
        } else {
            finalRes = local;
            mode = "local";
        }

        return ResponseEntity.ok(new DraftResponse(
                mode,
                finalRes.intent.name().toLowerCase(),
                finalRes.patch,
                finalRes.questions,
                List.of(finalRes.sourceText),
                "ok",
                null
        ));
    }

    private LocalParse parseLocal(String combined, List<Paper> projectPapers, List<Long> selected) {
        Intent intent = Intent.SEARCH;
        if (Pattern.compile("比较|对比|差异|随访|对比").matcher(combined).find()) intent = Intent.COMPARE;
        else if (Pattern.compile("核验|验证|引用|引文|原文|第几页").matcher(combined).find()) intent = Intent.VERIFY;
        else if (Pattern.compile("提取|抽取|汇总|列出|给我").matcher(combined).find()) intent = Intent.EXTRACT;

        String population = null;
        Matcher pm = Pattern.compile("(成人|儿童|老年|青少年|孕妇|婴儿|患者|健康人)").matcher(combined);
        if (pm.find()) population = pm.group(1);

        String format = null;
        if (Pattern.compile("表格|表").matcher(combined).find()) format = "table";
        else if (Pattern.compile("叙述|文本|paragraph", Pattern.CASE_INSENSITIVE).matcher(combined).find()) format = "narrative";
        else if (Pattern.compile("都|两种|均可").matcher(combined).find()) format = "both";

        List<String> dimensions = new ArrayList<>();
        if (Pattern.compile("随访|follow-?up", Pattern.CASE_INSENSITIVE).matcher(combined).find()) dimensions.add("随访时间");
        if (Pattern.compile("样本量|人数|例数").matcher(combined).find()) dimensions.add("样本量");
        if (Pattern.compile("终点|primary", Pattern.CASE_INSENSITIVE).matcher(combined).find()) dimensions.add("主要终点");
        if (Pattern.compile("风险|hazard|HR|RR|OR", Pattern.CASE_INSENSITIVE).matcher(combined).find()) dimensions.add("效应量");
        if (Pattern.compile("不良事件|AE|adverse", Pattern.CASE_INSENSITIVE).matcher(combined).find()) dimensions.add("不良事件");
        if (Pattern.compile("结论|发现|结果").matcher(combined).find()) dimensions.add("结论");

        List<Long> finalSelected = new ArrayList<>(selected);
        if (finalSelected.isEmpty()) {
            for (Paper p : projectPapers) {
                if (p.title() != null && combined.toLowerCase().contains(p.title().toLowerCase())) {
                    finalSelected.add(p.id());
                }
            }
        }
        if (finalSelected.isEmpty() && projectPapers.size() >= 2
                && Pattern.compile("这两|这三|两篇|三篇").matcher(combined).find()) {
            finalSelected.add(projectPapers.get(0).id());
            finalSelected.add(projectPapers.get(1).id());
        }

        List<String> missingPapers = new ArrayList<>();
        Matcher mm = Pattern.compile("(\\d{2,20})(?=(未上传|没上传|缺失|不在列表))").matcher(combined);
        while (mm.find()) missingPapers.add(mm.group(1));

        List<String> askFor = new ArrayList<>();
        if (population == null) askFor.add("population");
        if (finalSelected.isEmpty() && !Pattern.compile("新研究|新文献|最新研究").matcher(combined).find()) {
            askFor.add("uploadedPaper");
        }

        return new LocalParse(intent,
                new FieldPatch(null, population, format, dimensions, missingPapers, finalSelected),
                askFor, combined);
    }

    private LocalParse parseLocalFallback(String raw, LocalParse fallback) {
        if (raw == null || raw.isBlank()) return fallback;
        try {
            Intent intent = fallback.intent;
            String population = fallback.patch.population();
            String format = fallback.patch.format();
            List<String> dimensions = new ArrayList<>(fallback.patch.dimensions());
            List<String> askFor = new ArrayList<>();

            Matcher im = Pattern.compile("\"intent\"\\s*:\\s*\"(\\w+)\"").matcher(raw);
            if (im.find()) {
                String s = im.group(1).toLowerCase();
                switch (s) {
                    case "compare" -> intent = Intent.COMPARE;
                    case "verify" -> intent = Intent.VERIFY;
                    case "extract" -> intent = Intent.EXTRACT;
                    default -> intent = Intent.SEARCH;
                }
            }
            Matcher pm2 = Pattern.compile("\"population\"\\s*:\\s*\"([^\"]*)\"").matcher(raw);
            if (pm2.find()) population = pm2.group(1).isEmpty() ? null : pm2.group(1);
            Matcher fm = Pattern.compile("\"format\"\\s*:\\s*\"(table|narrative|both)\"").matcher(raw);
            if (fm.find()) format = fm.group(1);
            return new LocalParse(intent,
                    new FieldPatch(null, population, format, dimensions,
                            fallback.patch.missingPapers(), fallback.patch.selectedPaperIds()),
                    askFor, raw);
        } catch (Exception e) {
            return fallback;
        }
    }

    enum Intent { SEARCH, COMPARE, VERIFY, EXTRACT }

    record LocalParse(Intent intent, FieldPatch patch, List<String> questions, String sourceText) {}

    public record DraftRequest(
            @Size(max = 4000) String message,
            @Size(max = 8000) String existingDraft,
            List<Long> selectedPaperIds
    ) {}

    public record FieldPatch(
            String question,
            String population,
            String format,
            List<String> dimensions,
            List<String> missingPapers,
            List<Long> selectedPaperIds
    ) {}

    public record DraftResponse(
            String mode,
            String intent,
            FieldPatch patch,
            List<String> questions,
            List<String> sources,
            String status,
            String error
    ) {}
}