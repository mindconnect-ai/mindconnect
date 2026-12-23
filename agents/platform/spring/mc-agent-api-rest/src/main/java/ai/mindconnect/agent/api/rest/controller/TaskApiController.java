package ai.mindconnect.agent.api.rest.controller;

import ai.mindconnect.agent.api.service.ApiList;
import ai.mindconnect.agent.api.service.task.TaskView;
import ai.mindconnect.agent.api.service.task.UserTaskService;
import io.swagger.v3.oas.annotations.Operation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The caller's work on the task queue ({@link UserTaskService}): what a client shows as "running" beside
 * the sessions, and stops. Another user's task is a 404, like a missing one.
 */
@RestController
@RequestMapping("/api/tasks")
public class TaskApiController {

    private static final Logger log = LoggerFactory.getLogger(TaskApiController.class);

    private final UserTaskService userTaskService;

    public TaskApiController(UserTaskService userTaskService) {
        this.userTaskService = userTaskService;
    }

    @Operation(tags = "Tasks", summary = "List the caller's tasks",
            description = "The turns the caller submitted in this namespace and the tool calls of those turns, "
                    + "oldest first: queued, running or suspended. With active=false also the completed, failed "
                    + "and cancelled ones the queue still keeps. Each with id, type, kind (turn or tool_call), "
                    + "status, sessionId, parentTaskId, agentName, toolName, attempt, cancelRequested, "
                    + "submittedAt, startedAt, endedAt and error. What changes is on the user stream with "
                    + "tasks=true.")
    @GetMapping
    public ApiList<TaskView> getTasks(@RequestParam(defaultValue = "true") boolean active) {
        return ApiList.of(userTaskService.getTasks(active));
    }

    @Operation(tags = "Tasks", summary = "Read one of the caller's tasks")
    @GetMapping("/{taskId}")
    public TaskView getTask(@PathVariable String taskId) {
        return userTaskService.getTask(taskId);
    }

    @Operation(tags = "Tasks", summary = "Cancel one of the caller's tasks",
            description = "Cooperative: a task under way is asked to stop and ends as cancelled once its worker "
                    + "reaches the next check; an ended task stays as it is. Answers the task as it stands now.")
    @PostMapping("/{taskId}/cancel")
    public TaskView cancel(@PathVariable String taskId) {
        TaskView task = userTaskService.cancel(taskId);
        log.info("POST /api/tasks/{}/cancel → {}", taskId, task.status());
        return task;
    }
}
