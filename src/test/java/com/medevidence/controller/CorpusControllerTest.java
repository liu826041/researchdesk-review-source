package com.medevidence.controller;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class CorpusControllerTest {
    @Test void guideUsesOnlySelectedSourcesEvenWhenModelInventsDetails() throws Exception {
        var model = org.mockito.Mockito.mock(com.medevidence.service.LlmGateway.class);
        org.mockito.Mockito.when(model.isConfigured()).thenReturn(true);
        var corpus = new CorpusController(new ObjectMapper(), model);
        var selected = corpus.search("osimertinib", "", "", 0).papers().subList(0, 2);
        var first = selected.get(0);
        var second = selected.get(1);
        org.mockito.Mockito.when(model.chat(org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString()))
            .thenReturn(second.id() + " PMID 999999999 无对照组");
        var plan = corpus.guide(new CorpusController.Guide("研究设计", java.util.List.of(first.id(), second.id()))).get("summary");
        assertTrue(plan.contains(first.title()) && plan.contains(second.title()));
        assertTrue(plan.indexOf(second.id()) < plan.indexOf(first.id()));
        assertFalse(plan.contains("999999999") || plan.contains("无对照组"));
    }
    @Test void corpusQueriesPreserveProvenanceAndScope() throws Exception {
        var corpus=new CorpusController(new ObjectMapper(),null);
        var drug=corpus.search("奥希替尼","","",0);
        assertTrue(drug.total()>1000);
        assertEquals(corpus.search("osimertinib","","",0).matched(),drug.matched());
        assertTrue(drug.matched()>20);
        var following=corpus.search("奥希替尼","","",20);
        assertTrue(drug.papers().stream().noneMatch(following.papers()::contains));
        var term=drug.concepts().get(0);
        var filtered=corpus.search("奥希替尼","",term.term(),0);
        assertEquals(term.count(),filtered.matched());
        var p=filtered.papers().get(0);
        assertTrue(p.terms().contains(term.term()));
        assertTrue(corpus.search(p.id(),"","",0).papers().stream().anyMatch(x->x.id().equals(p.id())));
        var peers=corpus.related(p.id());
        assertFalse(peers.isEmpty());
        assertTrue(peers.size()<=5);
        double previous=Double.POSITIVE_INFINITY;
        for(var peer:peers){
            assertNotEquals(p.id(),peer.paper().id());
            assertFalse(peer.sharedTerms().isEmpty());
            assertTrue(p.terms().containsAll(peer.sharedTerms()));
            assertTrue(peer.paper().terms().containsAll(peer.sharedTerms()));
            assertTrue(peer.score()<=previous);
            previous=peer.score();
        }
        for(var edge:corpus.neighbors(p.id())){
            assertFalse(edge.pmids().contains(p.id()));
            assertTrue(edge.shared()>=edge.pmids().size());
            for(var id:edge.pmids())assertTrue(corpus.search(id,"",edge.term(),0).papers().stream().anyMatch(x->x.id().equals(id)));
        }
        assertEquals(0,corpus.search("找不到的查询","","",0).matched());
    }
}
