package com.vyapaarflow.controller;

import com.vyapaarflow.dto.ApiResponse;
import com.vyapaarflow.notification.NotificationDtos.NotificationChannelsStatusResponse;
import com.vyapaarflow.notification.NotificationDtos.SendReminderRequest;
import com.vyapaarflow.service.ReminderService;
import com.vyapaarflow.service.ReminderService.ReminderItemDto;
import com.vyapaarflow.service.ReminderService.RemindersOverviewDto;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/reminders")
public class ReminderController {

    private final ReminderService reminderService;

    public ReminderController(ReminderService reminderService) {
        this.reminderService = reminderService;
    }

    @GetMapping
    public ResponseEntity<ApiResponse<RemindersOverviewDto>> list() {
        return ResponseEntity.ok(ApiResponse.ok("Customer reminders loaded.", reminderService.listReminders()));
    }

    @GetMapping("/channels")
    public ResponseEntity<ApiResponse<NotificationChannelsStatusResponse>> channels() {
        return ResponseEntity.ok(ApiResponse.ok("Notification channel status loaded.", reminderService.getChannelStatuses()));
    }

    @PostMapping("/{id}/approve")
    @PreAuthorize("hasRole('OWNER')")
    public ResponseEntity<ApiResponse<ReminderItemDto>> approve(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.ok("Reminder approved for sharing or delivery.", reminderService.approveReminder(id)));
    }

    @PostMapping("/{id}/dismiss")
    @PreAuthorize("hasRole('OWNER')")
    public ResponseEntity<ApiResponse<ReminderItemDto>> dismiss(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.ok("Reminder dismissed.", reminderService.dismissReminder(id)));
    }

    @PostMapping("/{id}/mark-shared")
    @PreAuthorize("hasRole('OWNER')")
    public ResponseEntity<ApiResponse<ReminderItemDto>> markShared(@PathVariable Long id) {
        return ResponseEntity.ok(ApiResponse.ok("Reminder marked as manually shared.", reminderService.markManuallyShared(id)));
    }

    @PostMapping("/{id}/send")
    @PreAuthorize("hasRole('OWNER')")
    public ResponseEntity<ApiResponse<ReminderItemDto>> send(
            @PathVariable Long id,
            @RequestBody SendReminderRequest request) {
        ReminderItemDto updated = reminderService.sendReminder(id, request);
        String msg = "FAILED".equals(updated.status())
                ? "Provider delivery failed; review error and retry or share manually."
                : "Reminder dispatched via " + updated.deliveryChannel() + " (" + updated.status() + ").";
        return ResponseEntity.ok(ApiResponse.ok(msg, updated));
    }
}
