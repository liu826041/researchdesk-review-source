package com.medevidence.service;

import com.medevidence.controller.AgentsController;
import com.medevidence.controller.PaperController;
import com.medevidence.fixture.Fixtures;
import com.medevidence.model.Paper;
import com.medevidence.model.ReadingTask;
import com.medevidence.repository.ProjectRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import com.fasterxml.jackson.databind.ObjectMapper;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class ExportServiceIntegrationTest {

    @Autowired ExportService exportService;
    @Autowired AgentsController agents;
    @Autowired PaperController paperController;
    @Autowired ProjectRepository projects;

    private long projectId;

    @BeforeEach
    void setUp() {
        projectId = projects.save("export-it-proj", "").id();
    }

    private long uploadPaper(String filename, byte[] content) {
        MockMultipartFile file = new MockMultipartFile(
                "file", filename, MediaType.APPLICATION_PDF_VALUE, content);
        Object resp = paperController.upload(projectId, file).getBody();
        assertTrue(resp instanceof Paper, "upload should return Paper");
        return ((Paper) resp).id();
    }

    // ---------- 场景 1：只选 B 导出不含 A ----------
    @Test
    void exportMarkdown_onlySelectedPaperB_noPaperAClaims() throws Exception {
        uploadPaper("paperA.pdf", Fixtures.makePaperA());
        long pB = uploadPaper("paperB.pdf", Fixtures.makePaperB());

        AgentsController.CreateTaskRequest req = new AgentsController.CreateTaskRequest(
                projectId,
                "Results",
                null, null, List.of(), "narrative", List.of(pB));

        Map<String, Object> result = agents.runTask(req);
        ReadingTask task = (ReadingTask) result.get("task");

        assertEquals("succeeded", task.status(), task.errorMessage());
        var json = new ObjectMapper().readTree(exportService.export(task.id(), "json"));
        int citations = 0;
        String md = new String(exportService.export(task.id(), "md"), StandardCharsets.UTF_8);
        for (var row : json.required("claims")) {
            assertFalse(row.required("citations").isEmpty(), "每个测试结论应有引文");
            for (var cite : row.required("citations")) {
                assertEquals(pB, cite.required("paperId").asLong());
                String quote = cite.required("exactQuote").asText();
                assertFalse(quote.isBlank());
                assertTrue(md.contains("> " + quote));
                citations++;
            }
        }
        assertTrue(citations > 0, "至少要有一条来自 B 的实际引文");
    }

    @Test
    void exportMarkdown_rendersRequestedEvidenceSections() throws Exception {
        long paper = uploadPaper("paperA.pdf", Fixtures.makePaperA());
        for (String format : new String[]{"table", "narrative", "both", null}) {
            var req = new AgentsController.CreateTaskRequest(projectId, "Results", null,
                    null, List.of(), format, List.of(paper));
            ReadingTask task = (ReadingTask) agents.runTask(req).get("task");
            assertEquals("succeeded", task.status(), task.errorMessage());
            String md = new String(exportService.export(task.id(), "md"), StandardCharsets.UTF_8);
            md = md.split("## Agent 执行轨迹", 2)[0];
            boolean hasTable = "table".equals(format) || "both".equals(format);
            boolean hasParagraphs = !"table".equals(format);
            assertEquals(hasTable, md.contains("| Claim #"), "表头: " + format);
            assertEquals(hasTable, md.contains("| 1 |"), "首条证据数据行: " + format);
            assertEquals(hasParagraphs, md.contains("### ["), "段落标题: " + format);
            assertEquals(hasParagraphs, md.contains("> —— "), "段落引文来源: " + format);
        }
    }

    // ---------- 场景 3：跨项目 paperId 拒绝 ----------
    @Test
    void createTask_crossProjectPaperId_rejected() throws Exception {
        var p2 = projects.save("proj-2", "");
        MockMultipartFile file = new MockMultipartFile(
                "file", "cross.pdf", MediaType.APPLICATION_PDF_VALUE, Fixtures.makePaperA());
        Object resp = paperController.upload(p2.id(), file).getBody();
        assertTrue(resp instanceof Paper);
        long paperInP2 = ((Paper) resp).id();

        AgentsController.CreateTaskRequest req = new AgentsController.CreateTaskRequest(
                projectId,
                "test question",
                null, null, List.of(), null, List.of(paperInP2));

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> agents.runTask(req));
        assertTrue(ex.getMessage().contains("不属于项目"),
                "应拒绝跨项目 paper，实际异常: " + ex.getMessage());
    }
}