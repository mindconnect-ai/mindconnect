package ai.mindconnect.agent.api.rest.notification;

import java.util.Map;

import ai.mindconnect.agent.api.service.notification.NotificationApiService;
import ai.mindconnect.agent.api.service.notification.NotificationListView;
import ai.mindconnect.agent.management.port.in.ManagementRuntime;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** External REST API for the caller's notifications: what {@link NotificationApiService} does, as JSON. */
@Tag(name = "Notifications", description = "What the caller is told, until they dismiss it.")
@RestController
@RequestMapping("/api/notifications")
public class NotificationApiController {

    private final NotificationApiService notificationApiService;

    public NotificationApiController(ManagementRuntime runtime) {
        this.notificationApiService = new NotificationApiService(runtime);
    }

    @Operation(summary = "List the caller's open notifications",
            description = "Answers {data, unreadCount, actionRequired}, each notification {id, key, level, "
                    + "title, body, actionLabel, actionHref, createdAt, readAt}. Reading the list marks nothing "
                    + "read. 503 (not_configured) where the application keeps no notifications.")
    @GetMapping
    public NotificationListView getNotifications() {
        return notificationApiService.getNotifications();
    }

    @Operation(summary = "Mark the caller's notifications read", description = "Answers the list as it is now.")
    @PostMapping("/read")
    public NotificationListView markAllRead() {
        return notificationApiService.markAllRead();
    }

    @Operation(summary = "Dismiss a notification", description = "404 (not_found) for one that is not the caller's.")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> dismiss(@PathVariable String id) {
        notificationApiService.dismiss(id);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Dismiss all of the caller's notifications", description = "Answers {dismissed}.")
    @DeleteMapping
    public Map<String, Integer> dismissAll() {
        return Map.of("dismissed", notificationApiService.dismissAll());
    }
}
