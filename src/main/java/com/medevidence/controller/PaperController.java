package com.medevidence.controller;

import com.medevidence.model.EvidenceChunk;
import com.medevidence.model.Paper;
import com.medevidence.model.PaperPage;
import com.medevidence.model.ScoredChunk;
import com.medevidence.repository.ProjectRepository;
import com.medevidence.repository.PaperPageRepository;
import com.medevidence.repository.PaperRepository;
import com.medevidence.service.Bm25Service;
import com.medevidence.service.CitationVerifyService;
import com.medevidence.service.EvidenceChunkService;
import com.medevidence.service.PdfParseService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api")
public class PaperController {

    private final ProjectRepository projectRepo;
    private final PaperRepository paperRepo;
    private final PaperPageRepository pageRepo;
    private final PdfParseService pdfParseService;
    private final EvidenceChunkService chunkService;
    private final CitationVerifyService verifyService;
    private final Bm25Service bm25Service;

    public PaperController(ProjectRepository projectRepo,
                           PaperRepository paperRepo,
                           PaperPageRepository pageRepo,
                           PdfParseService pdfParseService,
                           EvidenceChunkService chunkService,
                           CitationVerifyService verifyService,
                           Bm25Service bm25Service) {
        this.projectRepo = projectRepo;
        this.paperRepo = paperRepo;
        this.pageRepo = pageRepo;
        this.pdfParseService = pdfParseService;
        this.chunkService = chunkService;
        this.verifyService = verifyService;
        this.bm25Service = bm25Service;
    }

    /** 上传 PDF 到指定项目，解析并切分 chunk。 */
    @PostMapping("/projects/{id}/papers")
    public ResponseEntity<?> upload(@PathVariable long id,
                                    @RequestParam("file") MultipartFile file) {
        if (!projectRepo.existsById(id)) {
            return ResponseEntity.notFound().build();
        }
        try {
            Paper paper = pdfParseService.uploadAndParse(id, file);
            // 上传成功就自动切 chunk，方便立刻检索/核验
            chunkService.chunkPaper(paper.id());
            return ResponseEntity.ok(paper);
        } catch (Exception e) {
            Map<String, String> err = new HashMap<>();
            err.put("error", e.getMessage());
            return ResponseEntity.badRequest().body(err);
        }
    }

    /** 列出项目下的所有文献。 */
    @GetMapping("/projects/{id}/papers")
    public ResponseEntity<?> listPapers(@PathVariable long id) {
        if (!projectRepo.existsById(id)) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(paperRepo.findByProjectId(id));
    }

    /** 查看某页原文。 */
    @GetMapping("/papers/{paperId}/pages/{page}")
    public ResponseEntity<PaperPage> getPage(@PathVariable long paperId,
                                             @PathVariable int page) {
        PaperPage pp = pdfParseService.getPage(paperId, page);
        return pp == null ? ResponseEntity.notFound().build() : ResponseEntity.ok(pp);
    }

    /** 重新对文献切 chunk（调试/重跑用）。 */
    @PostMapping("/papers/{paperId}/chunks")
    public List<EvidenceChunk> reChunk(@PathVariable long paperId) {
        return chunkService.chunkPaper(paperId);
    }

    /** 项目内简易词项检索（LIKE 模糊，兼容 RetrieveAgent 原有调用）。 */
    @GetMapping("/projects/{id}/search")
    public ResponseEntity<List<EvidenceChunk>> search(@PathVariable long id,
                                                      @RequestParam String keyword) {
        if (!projectRepo.existsById(id)) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(chunkService.searchInProject(id, keyword));
    }

    /**
     * 项目内 BM25 检索（带打分、snippet、别名扩展）。
     *
     * @param id            projectId（必须存在）
     * @param q             查询词，可为中/英/混排；内部会做别名扩展（糖化血红蛋白 ↔ HbA1c）
     * @param paperIds      可选 JSON 数组字符串，如 "[1,2]"；不传则在项目全量文献范围检索
     * @param topK          可选，默认 50；小于 1 时退回默认值
     */
    @GetMapping("/projects/{id}/bm25-search")
    public ResponseEntity<List<ScoredChunk>> bm25Search(
            @PathVariable long id,
            @RequestParam("q") String q,
            @RequestParam(value = "paperIds", required = false) String paperIds,
            @RequestParam(value = "topK", required = false) Integer topK) {
        if (!projectRepo.existsById(id)) {
            return ResponseEntity.notFound().build();
        }
        List<Long> scope = parseLongList(paperIds);
        int k = (topK == null || topK < 1) ? 50 : Math.min(topK, 500);
        return ResponseEntity.ok(bm25Service.search(id, q, scope, k));
    }

    /** 将 "[1,2,3]" 或 "1,2,3" 解析成 List<Long>；非法/空值返回 null。 */
    private List<Long> parseLongList(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String s = raw.trim();
        if (s.startsWith("[")) s = s.substring(1);
        if (s.endsWith("]")) s = s.substring(0, s.length() - 1);
        if (s.isBlank()) return null;
        try {
            return java.util.Arrays.stream(s.split(","))
                    .map(String::trim)
                    .filter(t -> !t.isEmpty())
                    .map(Long::parseLong)
                    .toList();
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 直接核验一条引用（不走 claim）。便于前端或测试脚本调用。
     * body: { paperId, pageNumber, exactQuote }
     */
    @PostMapping("/projects/{id}/verify")
    public CitationVerifyService.VerifyResult verify(@PathVariable long id,
                                                     @RequestBody VerifyRequest req) {
        return verifyService.verify(id, req.paperId, req.pageNumber, req.exactQuote);
    }

    public record VerifyRequest(long paperId, int pageNumber, String exactQuote) {}
}