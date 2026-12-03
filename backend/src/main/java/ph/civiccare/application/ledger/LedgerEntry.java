package ph.civiccare.application.ledger;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.Immutable;
import ph.civiccare.domain.common.Require;

/**
 * One block of the ledger. Never updated or deleted: each entry's hash covers the previous entry's
 * hash, so changing any old entry breaks every hash after it.
 */
@Entity
@Immutable
@Table(name = "ledger_entries")
public class LedgerEntry {

    @Id
    @Column(name = "seq")
    private long seq;

    @Column(name = "outbox_id", nullable = false, updatable = false)
    private UUID outboxId;

    @Column(name = "registration_id", nullable = false, updatable = false)
    private UUID registrationId;

    @Column(nullable = false, updatable = false)
    private String operation;

    @Column(nullable = false, updatable = false)
    private String payload;

    @Column(name = "prev_hash", nullable = false, updatable = false)
    private String prevHash;

    @Column(name = "entry_hash", nullable = false, updatable = false)
    private String entryHash;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    protected LedgerEntry() {
    }

    LedgerEntry(long seq, UUID outboxId, UUID registrationId, String operation, String payload,
                String prevHash, String entryHash, Instant createdAt) {
        this.seq = seq;
        this.outboxId = Require.notNull(outboxId, "outboxId");
        this.registrationId = Require.notNull(registrationId, "registrationId");
        this.operation = Require.notBlank(operation, "operation");
        this.payload = Require.notBlank(payload, "payload");
        this.prevHash = Require.notBlank(prevHash, "prevHash");
        this.entryHash = Require.notBlank(entryHash, "entryHash");
        this.createdAt = Require.notNull(createdAt, "createdAt");
    }

    public long seq() {
        return seq;
    }

    public String operation() {
        return operation;
    }

    public String payload() {
        return payload;
    }

    public String prevHash() {
        return prevHash;
    }

    public String entryHash() {
        return entryHash;
    }

    public Instant createdAt() {
        return createdAt;
    }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof LedgerEntry other && seq == other.seq);
    }

    @Override
    public int hashCode() {
        return Long.hashCode(seq);
    }

    @Override
    public String toString() {
        return "LedgerEntry[seq=" + seq + ", op=" + operation + "]";
    }
}
