package com.vyapaarflow.notification;

import java.time.Instant;
import java.util.List;

public class NotificationDtos {

    public record ChannelStatusDto(
            String channel,
            String displayName,
            boolean configured,
            String providerName,
            String statusLabel,
            String details
    ) {}

    public record NotificationChannelsStatusResponse(
            boolean qrConfigured,
            List<ChannelStatusDto> channels
    ) {}

    public record DeliveryResult(
            boolean success,
            boolean retryable,
            String channel,
            String providerStatus,
            String providerMessageId,
            String errorMessage
    ) {}

    public record SendReminderRequest(
            String channel,
            String recipientContact
    ) {}

    public record DeliveryHistoryEntry(
            Long id,
            Long reminderId,
            String action,
            String details,
            Instant createdAt
    ) {}
}
