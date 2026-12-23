package com.dellivery.rescue;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import java.util.List;
import java.util.Optional;

public interface RescueOutcomeRepository extends JpaRepository<RescueOutcome, Long> {
    Optional<RescueOutcome> findByShipmentId(Long shipmentId);

    long countByRescuedTrue();
    long countByOutcome(String outcome);

    @Query("SELECT COALESCE(SUM(r.estimatedRtoAvoidedInr), 0) FROM RescueOutcome r")
    long sumEstimatedRtoAvoidedInr();

    @Query("SELECT COALESCE(SUM(r.estimatedCostInr), 0) FROM RescueOutcome r")
    long sumEstimatedCostInr();

    @Query("SELECT COALESCE(AVG(r.resolutionSeconds), 0.0) FROM RescueOutcome r")
    double avgResolutionSeconds();

    @Query("SELECT r.resolutionSeconds FROM RescueOutcome r ORDER BY r.resolutionSeconds ASC")
    List<Long> findAllResolutionSecondsSorted();

    @Query("SELECT r.outcome, COUNT(r) FROM RescueOutcome r GROUP BY r.outcome")
    List<Object[]> countGroupedByOutcome();
}
