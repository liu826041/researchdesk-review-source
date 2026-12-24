package com.medevidence.service;

import org.springframework.core.io.ClassPathResource;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;

public final class CorpusFiles {
    private CorpusFiles() {}
    public static InputStream open(String name) throws IOException {
        String directory=System.getenv("RESEARCHDESK_CORPUS_DIR");
        if(directory==null || directory.isBlank())return new ClassPathResource("corpus/"+name).getInputStream();
        return Files.newInputStream(Path.of(directory).resolve(name));
    }
}
