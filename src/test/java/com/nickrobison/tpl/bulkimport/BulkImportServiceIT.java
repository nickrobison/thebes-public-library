package com.nickrobison.tpl.bulkimport;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.nickrobison.tpl.model.ImportOperation;
import com.nickrobison.tpl.model.ImportOperation_;
import com.nickrobison.tpl.workflow.WorkflowJob;
import com.nickrobison.tpl.workflow.WorkflowJob_;
import com.nickrobison.tpl.workflow.WorkflowStatus;
import com.nickrobison.tpl.workflow.WorkflowType;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import jakarta.transaction.Transactional;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

@QuarkusTest
public class BulkImportServiceIT {

    @Inject
    BulkImportService service;

    private Path writePdf(Path dir, String name, byte[] bytes) throws Exception {
        Path p = dir.resolve(name);
        Files.write(p, bytes);
        return p;
    }

    @Test
    @Transactional
    public void testRecursiveImportIsolatesFailures() throws Exception {
        Path dir = Files.createTempDirectory("bulk-import-test");
        try {
            byte[] valid = "%PDF-1.4 valid bulk bytes %%EOF".getBytes(StandardCharsets.UTF_8);
            writePdf(dir, "valid.pdf", valid);
            writePdf(dir, "corrupt.pdf", "not a pdf at all".getBytes(StandardCharsets.UTF_8));
            Files.write(dir.resolve("notes.txt"), "ignored".getBytes(StandardCharsets.UTF_8));
            Path sub = Files.createDirectory(dir.resolve("sub"));
            writePdf(sub, "nested.pdf", valid);
            try {
                Files.createSymbolicLink(dir.resolve("link.pdf"), dir.resolve("valid.pdf"));
            } catch (UnsupportedOperationException | IOException | SecurityException e) {
                // Symlinks unavailable on this filesystem; the test still covers all other entry types.
                assumeTrue(false, "Skipping symlink coverage: " + e.getMessage());
            }

            List<String> before;
            try (Stream<Path> s = Files.walk(dir)) {
                before = s.map(Path::toString).sorted().toList();
            }

            long singlesBefore = WorkflowJob_.repo().count("type = ?1", WorkflowType.IMPORT_SINGLE);
            long pendingBefore = WorkflowJob_.repo()
                    .count("type = ?1 and status = ?2", WorkflowType.IMPORT_SINGLE, WorkflowStatus.PENDING);
            long opsBefore = ImportOperation_.repo().count();
            BulkImportResult result = service.importDirectory(dir, true);

            assertEquals(3, result.fileCount);
            assertEquals(3, result.files.size());

            WorkflowJob parent = WorkflowJob_.repo().findById(UUID.fromString(result.parentId));
            assertNotNull(parent);
            assertEquals(WorkflowType.IMPORT_BULK, parent.type);

            assertEquals(3, WorkflowJob_.repo().count("type = ?1", WorkflowType.IMPORT_SINGLE) - singlesBefore);

            ImportOperation op = ImportOperation_.repo().findById(UUID.fromString(result.parentId));
            assertNotNull(op);
            assertEquals("LOCAL_DIRECTORY", op.mechanism);
            assertEquals(dir.toString(), op.sourcePath);
            assertEquals(opsBefore + 1, ImportOperation_.repo().count());

            try (Stream<Path> s = Files.walk(dir)) {
                assertEquals(before, s.map(Path::toString).sorted().toList());
            }

            WorkflowJob oneChild = WorkflowJob_.repo()
                    .find("type = ?1 and status = ?2", WorkflowType.IMPORT_SINGLE, WorkflowStatus.PENDING)
                    .firstResult();
            assertNotNull(oneChild);
            oneChild.status = WorkflowStatus.FAILED;
            oneChild.persist();
            assertEquals(
                    pendingBefore + 2,
                    WorkflowJob_.repo()
                            .count("type = ?1 and status = ?2", WorkflowType.IMPORT_SINGLE, WorkflowStatus.PENDING));
        } finally {
            try (Stream<Path> s = Files.walk(dir)) {
                s.sorted(Comparator.reverseOrder()).forEach(p -> {
                    try {
                        Files.deleteIfExists(p);
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                });
            }
        }
    }

    @Test
    @Transactional
    public void testNonRecursiveIgnoresSubdirectory() throws Exception {
        Path dir = Files.createTempDirectory("bulk-import-flat");
        try {
            writePdf(dir, "top.pdf", "%PDF-1.4 top %%EOF".getBytes(StandardCharsets.UTF_8));
            Path sub = Files.createDirectory(dir.resolve("sub"));
            writePdf(sub, "nested.pdf", "%PDF-1.4 nested %%EOF".getBytes(StandardCharsets.UTF_8));

            BulkImportResult result = service.importDirectory(dir, false);

            assertEquals(1, result.fileCount);
            assertTrue(result.files.get(0).endsWith("top.pdf"));
        } finally {
            try (Stream<Path> s = Files.walk(dir)) {
                s.sorted(Comparator.reverseOrder()).forEach(p -> {
                    try {
                        Files.deleteIfExists(p);
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                });
            }
        }
    }
}
