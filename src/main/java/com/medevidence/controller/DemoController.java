package com.medevidence.controller;

import com.medevidence.fixture.Fixtures;
import com.medevidence.model.Paper;
import com.medevidence.model.Project;
import com.medevidence.repository.ProjectRepository;
import com.medevidence.service.EvidenceChunkService;
import com.medevidence.service.PdfParseService;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 演示数据控制器：一键生成两份合成 PDF 并上传、解析、切 chunk。
 * 纯为前端工作台 demo 服务，生产环境可以通过配置开关禁用。
 * 不依赖 spring-test 的 MockMultipartFile，避免主源码编译时引入测试依赖。
 */
@RestController
@RequestMapping("/api/demo")
public class DemoController {

    private final ProjectRepository projectRepo;
    private final PdfParseService pdfParseService;
    private final EvidenceChunkService chunkService;

    public DemoController(ProjectRepository projectRepo,
                          PdfParseService pdfParseService,
                          EvidenceChunkService chunkService) {
        this.projectRepo = projectRepo;
        this.pdfParseService = pdfParseService;
        this.chunkService = chunkService;
    }

    @PostMapping("/seed")
    public ResponseEntity<Map<String, Object>> seed() throws IOException {
        return seedInternal("合成演示项目", "由 MedEvidence 工作台一键生成的 6 篇合成 PDF（含 4 篇肿瘤主题）");
    }

    /** 面向评委免安装离线入口：调用 /api/demo/offline-judge 即可获得带 6 篇预置文献的项目。 */
    @GetMapping("/offline-judge")
    public ResponseEntity<Map<String, Object>> offlineJudge() throws IOException {
        return seedInternal("评委离线演示项目", "面向评委免安装离线评审：6 篇合成双语教学文献（含肿瘤免疫、食管癌、乳腺癌、肺癌）");
    }

    private ResponseEntity<Map<String, Object>> seedInternal(String projectName, String description) throws IOException {
        Project project = projectRepo.save(projectName, description);

        MultipartFile fileA = new ByteArrayMultipart(
                "SYNTHETIC_PAPER_A.pdf", MediaType.APPLICATION_PDF_VALUE, Fixtures.makePaperA());
        MultipartFile fileB = new ByteArrayMultipart(
                "SYNTHETIC_PAPER_B.pdf", MediaType.APPLICATION_PDF_VALUE, Fixtures.makePaperB());
        MultipartFile fileC = new ByteArrayMultipart(
                "SYNTHETIC_PAPER_C_TUMOR_IMMUNOLOGY.pdf", MediaType.APPLICATION_PDF_VALUE, Fixtures.makePaperC_TumorImmunology());
        MultipartFile fileD = new ByteArrayMultipart(
                "SYNTHETIC_PAPER_D_ESOPHAGEAL.pdf", MediaType.APPLICATION_PDF_VALUE, Fixtures.makePaperD_Esophageal());
        MultipartFile fileE = new ByteArrayMultipart(
                "SYNTHETIC_PAPER_E_BREAST.pdf", MediaType.APPLICATION_PDF_VALUE, Fixtures.makePaperE_Breast());
        MultipartFile fileF = new ByteArrayMultipart(
                "SYNTHETIC_PAPER_F_LUNG.pdf", MediaType.APPLICATION_PDF_VALUE, Fixtures.makePaperF_Lung());

        Paper paperA = pdfParseService.uploadAndParse(project.id(), fileA);
        Paper paperB = pdfParseService.uploadAndParse(project.id(), fileB);
        Paper paperC = pdfParseService.uploadAndParse(project.id(), fileC);
        Paper paperD = pdfParseService.uploadAndParse(project.id(), fileD);
        Paper paperE = pdfParseService.uploadAndParse(project.id(), fileE);
        Paper paperF = pdfParseService.uploadAndParse(project.id(), fileF);
        chunkService.chunkPaper(paperA.id());
        chunkService.chunkPaper(paperB.id());
        chunkService.chunkPaper(paperC.id());
        chunkService.chunkPaper(paperD.id());
        chunkService.chunkPaper(paperE.id());
        chunkService.chunkPaper(paperF.id());

        Map<String, Object> resp = new LinkedHashMap<>();
        resp.put("projectId", project.id());
        resp.put("papers", Map.of(
                "paperA", paperA,
                "paperB", paperB,
                "paperC_tumorImmunology", paperC,
                "paperD_esophagus", paperD,
                "paperE_breast", paperE,
                "paperF_lung", paperF));
        resp.put("message", "已生成 1 个项目 + 6 篇合成 PDF（已解析并切 chunk）");
        return ResponseEntity.ok(resp);
    }

    /**
     * 极简 MultipartFile 适配器：把 byte[] 包装成 MultipartFile。
     * 不依赖 spring-test，主源码即可编译。仅在 DemoController 内部使用。
     */
    private static final class ByteArrayMultipart implements MultipartFile {
        private final String name;
        private final String contentType;
        private final byte[] data;

        ByteArrayMultipart(String name, String contentType, byte[] data) {
            this.name = name;
            this.contentType = contentType;
            this.data = data;
        }

        @Override public String getName() { return "file"; }
        @Override public String getOriginalFilename() { return name; }
        @Override public String getContentType() { return contentType; }
        @Override public boolean isEmpty() { return data == null || data.length == 0; }
        @Override public long getSize() { return data == null ? 0 : data.length; }
        @Override public byte[] getBytes() { return data == null ? new byte[0] : data; }
        @Override public InputStream getInputStream() { return new ByteArrayInputStream(getBytes()); }
        @Override public void transferTo(java.io.File dest) throws IOException {
            java.nio.file.Files.write(dest.toPath(), getBytes());
        }
    }
}
