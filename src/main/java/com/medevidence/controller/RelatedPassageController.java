package com.medevidence.controller;

import com.medevidence.service.RelatedPassageService;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
public class RelatedPassageController {
    private final RelatedPassageService service;
    public RelatedPassageController(RelatedPassageService service) { this.service = service; }
    @GetMapping("/api/projects/{projectId}/chunks/{chunkId}/related")
    public List<RelatedPassageService.Passage> find(@PathVariable long projectId,@PathVariable long chunkId) {
        return service.find(projectId,chunkId);
    }
}
