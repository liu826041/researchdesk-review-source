package com.medevidence.controller;

import com.medevidence.service.EvidencePipeline;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api/projects/{project}/evidence-pipeline")
public class EvidencePipelineController {
    private final EvidencePipeline pipeline;
    public EvidencePipelineController(EvidencePipeline pipeline){this.pipeline=pipeline;}
    public record Input(String question){}
    @GetMapping public List<EvidencePipeline.Snapshot> history(@PathVariable long project)throws Exception{return pipeline.history(project);}
    @PostMapping public EvidencePipeline.Snapshot run(@PathVariable long project,@RequestBody Input input)throws Exception{return pipeline.run(project,input.question());}
    @PostMapping("/{id}/restore") public EvidencePipeline.Snapshot restore(@PathVariable long project,@PathVariable String id)throws Exception{return pipeline.restore(project,id);}
}
