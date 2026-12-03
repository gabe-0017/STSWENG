package ph.civiccare.application.auth;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface AccessRequestRepository extends JpaRepository<AccessRequest, UUID> {

    boolean existsByEmailAndStatus(String email, AccessRequestStatus status);

    Optional<AccessRequest> findFirstByEmailOrderByCreatedAtDesc(String email);

    Page<AccessRequest> findByStatus(AccessRequestStatus status, Pageable pageable);

    Page<AccessRequest> findAllBy(Pageable pageable);

    long countByStatus(AccessRequestStatus status);
}
