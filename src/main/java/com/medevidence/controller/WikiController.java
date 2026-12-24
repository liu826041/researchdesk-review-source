package com.medevidence.controller;

import com.medevidence.service.EvidenceWiki;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.io.IOException;
import com.medevidence.service.TopicBriefService;

@RestController
@RequestMapping("/api/projects/{project}/wiki")
public class WikiController {
    private final EvidenceWiki wiki;
    private final TopicBriefService briefs;
    public WikiController(EvidenceWiki wiki, TopicBriefService briefs) {
        this.wiki = wiki;
        this.briefs = briefs;
    }
    @GetMapping("/{topic}/brief")
    public org.springframework.http.ResponseEntity<TopicBriefService.Brief> savedBrief(@PathVariable long project,@PathVariable long topic) throws java.io.IOException {
        return briefs.saved(project,topic).map(org.springframework.http.ResponseEntity::ok)
                .orElseGet(()->org.springframework.http.ResponseEntity.noContent().build());
    }
    @PostMapping("/{topic}/brief")
    public TopicBriefService.Brief brief(@PathVariable long project, @PathVariable long topic)
            throws IOException, InterruptedException {
        return briefs.build(project, topic);
    }
    public record TopicInput(String title) {}
    @GetMapping public List<EvidenceWiki.Topic> list(@PathVariable long project) { return wiki.topics(project); }
    @PostMapping public EvidenceWiki.Topic save(@PathVariable long project,@RequestBody TopicInput input) {
        return wiki.save(project,input.title());
    }
    @GetMapping("/{topic}") public List<EvidenceWiki.Entry> entries(@PathVariable long project,@PathVariable long topic) {
        return wiki.entries(project,topic);
    }
}
