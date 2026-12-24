package com.medevidence.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.medevidence.controller.CorpusController;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class MethodComparisonTest {
    @Test void candidatesAndMethodEvidenceHaveDifferentDenominators() throws Exception {
        var mapper=new ObjectMapper();
        var service=new MethodComparisonService(mapper,null);
        var controller=new CorpusController(mapper,null,service);
        var first=controller.compareMethods("奥希替尼研究用了哪些方法？",null,0);
        assertEquals(List.of("osimertinib"),first.terms());
        assertTrue(first.matchingRecords()>first.withEvidence());
        assertTrue(first.withEvidence()>8);
        var narrowed=controller.compareMethods("奥希替尼",null,0,"T790M");
        assertTrue(narrowed.withEvidence()>0);
        assertEquals(first.entityCounts().get("T790M"),narrowed.withEvidence());
        assertTrue(narrowed.studies().stream().allMatch(study->study.cells().values().stream()
            .anyMatch(cell->cell.entities().contains("T790M"))));
        var second=controller.compareMethods("奥希替尼研究用了哪些方法？",null,8);
        assertTrue(second.studies().stream().noneMatch(first.studies()::contains));
        for(var study:first.studies())for(var cell:study.cells().values()){
            assertFalse(cell.quote().isBlank());
            assertTrue(cell.url().startsWith("https://pmc.ncbi.nlm.nih.gov/articles/PMC"));
            assertTrue(study.license().contains("creativecommons.org/licenses/by/"));
            assertTrue(cell.locator().contains("段"));
        }
        assertEquals(0,controller.compareMethods("不存在的专题",null,0).withEvidence());
    }
}
