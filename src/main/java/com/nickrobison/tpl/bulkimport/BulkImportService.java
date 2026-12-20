package com.nickrobison.tpl.bulkimport;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.nickrobison.tpl.model.ImportOperation;
import com.nickrobison.tpl.workflow.WorkflowJob;
import com.nickrobison.tpl.workflow.WorkflowPayload;
import com.nickrobison.tpl.workflow.WorkflowStatus;
import com.nickrobison.tpl.workflow.WorkflowType;
import jakarta.enterprise.context.ApplicationScoped;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

@ApplicationScoped
public class BulkImportService {

    private final ObjectMapper objectMapper;

    public BulkImportService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    public BulkImportResult importDirectory(Path dir, boolean recursive) throws Exception {
        List<String> files = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(dir, recursive ? Integer.MAX_VALUE : 1)) {
            walk.filter(p -> !Files.isDirectory(p))
                .filter(p -> !Files.isSymbolicLink(p))
                .filter(p -> p.toString().endsWith(".pdf"))
                .forEach(p -> files.add(p.toString()));
        }

        WorkflowJob parent = new WorkflowJob();
        parent.id = UUID.randomUUID();
        parent.type = WorkflowType.IMPORT_BULK;
        parent.status = WorkflowStatus.PENDING;
        parent.payload = objectMapper.writeValueAsString(new BulkImportPayload(dir.toString(), recursive));
        parent.submittedAt = Instant.now();
        parent.persist();

        ImportOperation op = new ImportOperation();
        op.id = parent.id;
        op.mechanism = "LOCAL_DIRECTORY";
        op.sourcePath = dir.toString();
        op.status = "PENDING";
        op.submittedAt = Instant.now();
        op.persist();

        for (String filePath : files) {
            WorkflowJob child = new WorkflowJob();
            child.id = UUID.randomUUID();
            child.type = WorkflowType.IMPORT_SINGLE;
            child.status = WorkflowStatus.PENDING;
            String filename = Paths.get(filePath).getFileName().toString();
            child.payload = objectMapper.writeValueAsString(
                    WorkflowPayload.bulkChild(filePath, filename, parent.id));
            child.submittedAt = Instant.now();
            child.persist();
        }

        return new BulkImportResult(parent.id.toString(), files.size(), files);
    }
}
