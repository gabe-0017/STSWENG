package ph.civiccare.domain.audit;

import java.util.UUID;

/** Records who did what and when. Calls run inside the caller's transaction. */
public interface AuditTrail {

    /** Actor recorded for actions the system takes by itself, such as the daily expiry job. */
    UUID SYSTEM_ACTOR = new UUID(0L, 0L);

    void record(UUID actorId, AuditAction action, UUID targetId, String details);
}
