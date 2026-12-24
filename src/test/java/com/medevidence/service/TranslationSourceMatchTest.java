package com.medevidence.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import java.io.IOException;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class TranslationSourceMatchTest {
    @Test void teachingTranslationFollowsPageContentAcrossDatabaseIds() throws Exception {
        var model = mock(LlmGateway.class);
        var service = new TranslationService(model, new ObjectMapper());
        String original = """
            SYNTHETIC TEACHING MATERIAL - Paper F
            EGFR-TKI Osimertinib vs Chemotherapy in EGFR-Mutant Advanced NSCLC
            Synthetic Authors: Chen, Liu, He
            Page 1 of 3
            Introduction. EGFR mutations are present in 15-40% of NSCLC patients.
            Objective. Compare progression-free survival (PFS) of osimertinib vs standard chemotherapy.
            Methods. Randomized phase III trial, 316 treatment-naive patients with EGFR exon 19 deletion or L858R.
            """;
        var result = service.translatePage(917, 1, original);
        assertEquals(TranslationService.TranslationSource.MANUAL_FIXTURE, result.source());
        assertTrue(result.zh().contains("奥希替尼"));
        assertThrows(IOException.class, () -> service.translatePage(6, 1, "A different paper."));
    }
}
