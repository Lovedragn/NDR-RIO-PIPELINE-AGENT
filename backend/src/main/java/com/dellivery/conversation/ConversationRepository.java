package com.dellivery.conversation;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import java.util.List;
import java.util.Optional;

public interface ConversationRepository extends JpaRepository<Conversation, Long> {
    Optional<Conversation> findByConversationCode(String conversationCode);
    Optional<Conversation> findByShipmentId(Long shipmentId);
    Optional<Conversation> findByShipmentAwb(String awb);
    List<Conversation> findByStatus(ConversationStatus status);

    long countByStatus(ConversationStatus status);
    long countByLastOutboundAtIsNotNull();
    long countByLastCustomerReplyAtIsNotNull();

    @Query("SELECT c.language, COUNT(c) FROM Conversation c GROUP BY c.language")
    List<Object[]> countGroupedByLanguage();

    @Query("SELECT c.status, COUNT(c) FROM Conversation c GROUP BY c.status")
    List<Object[]> countGroupedByStatus();
}
