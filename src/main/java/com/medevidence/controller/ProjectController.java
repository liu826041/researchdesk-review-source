package com.medevidence.controller;

import com.medevidence.model.Project;
import com.medevidence.repository.ProjectRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** 阅读项目 CRUD。所有文献查询都必须约束 projectId。 */
@RestController
@RequestMapping("/api/projects")
public class ProjectController {

    private final ProjectRepository repo;

    public ProjectController(ProjectRepository repo) {
        this.repo = repo;
    }

    @GetMapping
    public List<Project> list() {
        return repo.findAll();
    }

    @PostMapping
    public Project create(@Valid @RequestBody CreateProjectRequest req) {
        return repo.save(req.name(), req.description());
    }

    @GetMapping("/{id}")
    public ResponseEntity<Project> get(@PathVariable long id) {
        Project p = repo.findById(id);
        return p == null ? ResponseEntity.notFound().build() : ResponseEntity.ok(p);
    }

    public record CreateProjectRequest(
            @NotBlank @Size(max = 200) String name,
            @Size(max = 1000) String description
    ) {}
}