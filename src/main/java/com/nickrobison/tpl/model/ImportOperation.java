package com.nickrobison.tpl.model;

import io.quarkus.data.hibernate.ManagedEntity;
import io.quarkus.data.hibernate.ManagedRepository;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "import_operations")
public class ImportOperation implements ManagedEntity.CustomId {
    @Id
    public UUID id = UUID.randomUUID();

    public String mechanism;
    public String sourcePath;
    public String originalFilename;
    public String status;
    public Instant submittedAt = Instant.now();
    public Instant completedAt;

    public interface Repo extends ManagedRepository.CustomId<ImportOperation, UUID> {}
}
