package com.medevidence.service;

import org.junit.jupiter.api.Test;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

class EvidencePipelineTest {
    private final EvidencePipeline.Source low=new EvidencePipeline.Source(1,2,"HR=0.50 (95% CI 0.40–0.63)","CONFIRMED");
    private EvidencePipeline.Source high(long paper,String metric,String status){
        return new EvidencePipeline.Source(paper,1,metric+"=2.00 (95% CI 1.60–2.50)",status);
    }
    @Test void oppositeVerifiedIntervalsInDifferentPapersRequestReview(){
        assertTrue(EvidencePipeline.review(List.of(low,high(2,"HR","CONFIRMED"))).contains("请人工核对"));
    }
    @Test void unrelatedOrUnverifiedIntervalsAreNotUsed(){
        for(var s:List.of(high(1,"HR","CONFIRMED"),high(2,"OR","CONFIRMED"),high(2,"HR","WRONG_PAGE")))
            assertFalse(EvidencePipeline.review(List.of(low,s)).contains("请人工核对"));
    }
}
