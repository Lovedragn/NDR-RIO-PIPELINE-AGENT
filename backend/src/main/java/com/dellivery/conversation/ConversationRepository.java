package com.dellivery.conversation;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface ConversationRepository extends JpaRepository<Conversation, Long> {
    Optional<Conversation> findByConversationCode(String conversationCode);
    Optional<Conversation> findByShipmentId(Long shipmentId);
    Optional<Conversation> findByShipmentAwb(String awb);
    List<Conversation> findByStatus(ConversationStatus status);
}
