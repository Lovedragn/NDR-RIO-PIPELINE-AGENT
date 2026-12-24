package com.dellivery.conversation;

public enum ConversationStatus {
    CREATED,
    WAITING_FOR_CUSTOMER,
    COLLECTING_DETAILS,
    WAITING_FOR_CONFIRMATION,
    ACTION_PENDING,
    RESOLVED,
    ESCALATED,
    OPTED_OUT
}
