package com.medevidence;

import com.medevidence.controller.PaperController;
import com.medevidence.fixture.Fixtures;
import com.medevidence.model.Paper;
import com.medevidence.repository.PaperRepository;
import com.medevidence.repository.ProjectRepository;
import com.medevidence.service.CitationVerifyService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;

import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest
class MedEvidenceApplicationTests {

    @Autowired ProjectRepository projectRepo;
    @Autowired PaperRepository paperRepo;
    @Autowired PaperController paperController;
    @Autowired CitationVerifyService verifyService;

    @Autowired com.medevidence.repository.EvidenceChunkRepository chunks;
    @Autowired com.medevidence.service.RelatedPassageService related;

    @Test
    void sparseVectorSearchPreservesScopeAndSource() {
        var first = chunks.insert(paperAId, 1, "Results", "quasar xenon", "quasar xenon", 0, 12);
        var second = chunks.insert(paperBId, 2, "Results", "quasar xenon", "quasar xenon", 0, 12);
        var hits = related.find(projectId, first.id());
        assertFalse(hits.isEmpty());
        assertEquals(second.id().longValue(), hits.get(0).chunkId());
        assertEquals(1.0, hits.get(0).similarity(), 0.000001);
        assertEquals(2, hits.get(0).page());
        assertEquals(hits, related.find(projectId, first.id()));
        assertTrue(related.find(projectRepo.save("other", "").id(), first.id()).isEmpty());
    }

    @Autowired com.medevidence.service.EvidenceWiki wiki;
    @Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

    @Test
    void wikiCollectsOnlyVerifiedProjectEvidence() {
        var topic = wiki.save(projectId, "marker");
        assertEquals(topic, wiki.save(projectId, " marker "));
        assertTrue(wiki.entries(projectId, topic.id()).isEmpty());
        jdbc.update("INSERT INTO reading_task(project_id,question,status) VALUES(?,?,?)",projectId,"Marker change","succeeded");
        long task = jdbc.queryForObject("SELECT MAX(id) FROM reading_task WHERE project_id=?",Long.class,projectId);
        jdbc.update("INSERT INTO claim(task_id,statement) VALUES(?,?)",task,"Reported outcome");
        long claim = jdbc.queryForObject("SELECT MAX(id) FROM claim WHERE task_id=?",Long.class,task);
        for(String status : java.util.List.of("verified","failed"))
            jdbc.update("INSERT INTO citation(claim_id,paper_id,page_number,exact_quote,verify_status) VALUES(?,?,?,?,?)",
                claim,paperAId,2,"a source sentence",status);
        var entries=wiki.entries(projectId,topic.id());
        assertEquals(1,entries.size());
        assertEquals(2,entries.get(0).page());
        assertEquals("a source sentence",entries.get(0).quote());
        assertTrue(wiki.entries(projectRepo.save("separate", "").id(),topic.id()).isEmpty());
    }

    private long projectId;
    private long paperAId;
    private long paperBId;

    @BeforeEach
    void setup() throws Exception {
        projectId = projectRepo.save("test-proj", "").id();

        byte[] a = Fixtures.makePaperA();
        byte[] b = Fixtures.makePaperB();

        paperAId = uploadAndGetId("paperA.pdf", a);
        paperBId = uploadAndGetId("paperB.pdf", b);
    }

    private long uploadAndGetId(String filename, byte[] content) {
        MockMultipartFile file = new MockMultipartFile(
                "file", filename, MediaType.APPLICATION_PDF_VALUE,
                content);
        Object resp = paperController.upload(projectId, file).getBody();
        assertTrue(resp instanceof Paper, "upload should return Paper");
        return ((Paper) resp).id();
    }

    @Test
    @DisplayName("正确引用返回 CONFIRMED")
    void correctQuoteOnRightPage() {
        String quote = "A UNIQUE SENTENCE FOR VERIFICATION TESTING.";
        var result = verifyService.verify(projectId, paperAId, 2, quote);
        assertEquals(CitationVerifyService.VerifyStatus.CONFIRMED, result.status());
        assertTrue(result.normalizedQuote().contains("unique"));
        assertNotNull(result.context());
    }

    @Test
    @DisplayName("引用存在但页码错误返回 WRONG_PAGE 并提供候选页码")
    void correctQuoteWrongPage() {
        String quote = "A UNIQUE SENTENCE FOR VERIFICATION TESTING.";
        var result = verifyService.verify(projectId, paperAId, 1, quote);
        assertEquals(CitationVerifyService.VerifyStatus.WRONG_PAGE, result.status());
        assertNotNull(result.message());
        assertTrue(result.message().contains("2"), "should hint correct page number");
    }

    @Test
    @DisplayName("精确引文找不到，但页码正确且有高相似片段返回 PARAPHRASED")
    void paraphrasedQuote() {
        // 故意把 "VERIFICATION" 改成 "VERIFYING"
        String quote = "A UNIQUE SENTENCE FOR VERIFYING TESTING.";
        var result = verifyService.verify(projectId, paperAId, 2, quote);
        assertEquals(CitationVerifyService.VerifyStatus.PARAPHRASED, result.status());
    }

    @Test
    @DisplayName("引文完全来自另一篇文献返回 WRONG_PAPER")
    void quoteFromWrongPaper() {
        String quote = "A DIFFERENT UNIQUE SENTENCE ONLY IN PAPER B PAGE 2.";
        var result = verifyService.verify(projectId, paperAId, 2, quote);
        assertEquals(CitationVerifyService.VerifyStatus.WRONG_PAPER, result.status());
        assertTrue(result.message().contains("B") || result.message().contains("另一篇"));
    }
}