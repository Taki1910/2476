package com.shoecommerce.branch;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface LocationRepository extends JpaRepository<Location, Long> {

    Optional<Location> findByPublicId(UUID publicId);

    List<Location> findByPublicIdIn(Collection<UUID> publicIds);

    @Query("""
            select location from Location location
            join fetch location.branch branch
            where location.publicId = :publicId
              and location.enabled = true
              and branch.enabled = true
            """)
    Optional<Location> findEnabledByPublicId(@Param("publicId") UUID publicId);
}
