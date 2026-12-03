package ph.civiccare.application.auth;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;
import ph.civiccare.domain.account.Role;
import ph.civiccare.domain.common.ConflictException;
import ph.civiccare.domain.common.Require;

/**
 * A request for an LGU staff or establishment account. The password is chosen by the requester and
 * stored hashed; it only becomes a real login once a government admin approves the request.
 */
@Entity
@Table(name = "access_requests")
public class AccessRequest {

    private static final int MAX_REASON = 500;

    @Id
    private UUID id;

    @Column(nullable = false)
    private String email;

    @Column(name = "password_hash", nullable = false)
    private String passwordHash;

    @Column(name = "full_name", nullable = false)
    private String fullName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Role role;

    @Column(nullable = false)
    private String details;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AccessRequestStatus status;

    @Column
    private String reason;

    @Column(name = "reviewed_by")
    private UUID reviewedBy;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Version
    private Long version;

    protected AccessRequest() {
    }

    AccessRequest(String email, String passwordHash, String fullName, Role role, String details, Instant now) {
        this.id = UUID.randomUUID();
        this.email = Require.notBlank(email, "email");
        this.passwordHash = Require.notBlank(passwordHash, "passwordHash");
        this.fullName = Require.notBlank(fullName, "fullName");
        this.role = Require.notNull(role, "role");
        this.details = Require.notBlank(details, "details");
        this.createdAt = Require.notNull(now, "now");
        this.status = AccessRequestStatus.PENDING;
    }

    void approve(UUID adminId, Instant now) {
        requirePending();
        this.status = AccessRequestStatus.APPROVED;
        this.reviewedBy = adminId;
        this.reviewedAt = now;
    }

    void reject(UUID adminId, String why, Instant now) {
        requirePending();
        this.reason = Require.maxLength(Require.notBlank(why, "reason"), MAX_REASON, "reason");
        this.status = AccessRequestStatus.REJECTED;
        this.reviewedBy = adminId;
        this.reviewedAt = now;
    }

    private void requirePending() {
        if (status != AccessRequestStatus.PENDING) {
            throw new ConflictException("This request was already decided (" + status + ")");
        }
    }

    public UUID id() {
        return id;
    }

    public String email() {
        return email;
    }

    public String passwordHash() {
        return passwordHash;
    }

    public String fullName() {
        return fullName;
    }

    public Role role() {
        return role;
    }

    public String details() {
        return details;
    }

    public AccessRequestStatus status() {
        return status;
    }

    public String reason() {
        return reason;
    }

    public Instant reviewedAt() {
        return reviewedAt;
    }

    public Instant createdAt() {
        return createdAt;
    }

    @Override
    public boolean equals(Object o) {
        return this == o || (o instanceof AccessRequest other && id.equals(other.id));
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }

    @Override
    public String toString() {
        return "AccessRequest[id=" + id + ", status=" + status + "]";
    }
}
