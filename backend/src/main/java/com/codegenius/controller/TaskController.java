package com.codegenius.controller;

import com.codegenius.agent.FileSystemAgent;
import com.codegenius.agent.WorkflowCoordinatorAgent;
import com.codegenius.model.TaskContext;
import com.codegenius.service.DiffService;
import com.codegenius.service.ResourceMonitorService;
import com.codegenius.service.TaskService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * 任务管理 REST API
 */
@Tag(name = "任务管理", description = "代码生成任务的创建、查询、回滚、差异对比等操作")
@RestController
@RequestMapping("/api/task")
public class TaskController {

    private static final Logger log = LoggerFactory.getLogger(TaskController.class);

    private final TaskService taskService;
    private final FileSystemAgent fileSystemAgent;
    private final DiffService diffService;
    private final ResourceMonitorService resourceMonitorService;
    private final WorkflowCoordinatorAgent workflowCoordinatorAgent;

    public TaskController(TaskService taskService,
                          FileSystemAgent fileSystemAgent,
                          DiffService diffService,
                          ResourceMonitorService resourceMonitorService,
                          WorkflowCoordinatorAgent workflowCoordinatorAgent) {
        this.taskService = taskService;
        this.fileSystemAgent = fileSystemAgent;
        this.diffService = diffService;
        this.resourceMonitorService = resourceMonitorService;
        this.workflowCoordinatorAgent = workflowCoordinatorAgent;
    }

    /**
     * 创建代码生成任务
     */
    @Operation(summary = "创建代码生成任务", description = "提交需求描述，启动全流程代码生成")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "任务创建成功"),
            @ApiResponse(responseCode = "400", description = "参数错误")
    })
    @SuppressWarnings("unchecked")
    @PostMapping("/create")
    public ResponseEntity<Map<String, Object>> createTask(@RequestBody Map<String, Object> request) {
        String requirement = (String) request.get("requirement");
        String projectPath = (String) request.get("projectPath");
        List<String> filePaths = (List<String>) request.get("filePaths");
        String workflowMode = (String) request.get("workflowMode");

        if (requirement == null || requirement.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("error", "需求内容不能为空"));
        }

        TaskContext context = taskService.createTask(requirement, projectPath, filePaths, workflowMode);

        return ResponseEntity.ok(Map.of(
                "taskId", context.getTaskId(),
                "status", context.getStatus().name(),
                "compileMode", context.getCompileMode().name()
        ));
    }

    /**
     * 查询任务状态
     */
    @Operation(summary = "查询任务状态", description = "根据任务ID查询任务执行状态和详情")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "查询成功"),
            @ApiResponse(responseCode = "404", description = "任务不存在")
    })
    @GetMapping("/{taskId}")
    public ResponseEntity<Object> getTask(
            @Parameter(description = "任务ID") @PathVariable String taskId) {
        TaskContext context = taskService.getTask(taskId);
        if (context == null) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(context);
    }

    /**
     * 回滚指定任务的文件变更
     */
    @Operation(summary = "回滚任务", description = "将指定任务修改的所有文件恢复到修改前的状态")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "回滚成功"),
            @ApiResponse(responseCode = "404", description = "任务不存在或无备份")
    })
    @PostMapping("/{taskId}/rollback")
    public ResponseEntity<Map<String, Object>> rollbackTask(
            @Parameter(description = "任务 ID") @PathVariable String taskId) {
        TaskContext context = taskService.getTask(taskId);
        if (context == null) {
            return ResponseEntity.notFound().build();
        }

        String projectPath = context.getProjectPath();
        if (projectPath == null || projectPath.isBlank()) {
            log.warn("回滚操作：项目路径为空， taskId={}", taskId);
            return ResponseEntity.ok(Map.of(
                    "taskId", taskId,
                    "rollbackCount", 0,
                    "message", "项目路径未设置，无法回滚"
            ));
        }

        int rollbackCount = fileSystemAgent.rollback(taskId, projectPath);
        if (rollbackCount == 0) {
            return ResponseEntity.ok(Map.of(
                    "taskId", taskId,
                    "rollbackCount", 0,
                    "message", "未找到备份文件，无法回滚"
            ));
        }

        return ResponseEntity.ok(Map.of(
                "taskId", taskId,
                "rollbackCount", rollbackCount,
                "message", String.format("已成功回滚 %d 个文件", rollbackCount)
        ));
    }

    /**
     * 查看指定任务的代码差异
     */
    @Operation(summary = "查看代码差异", description = "对比备份文件与当前文件的差异（Unified Diff格式）")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "差异对比成功"),
            @ApiResponse(responseCode = "404", description = "任务不存在")
    })
    @GetMapping("/{taskId}/diff")
    public ResponseEntity<Object> getTaskDiff(
            @Parameter(description = "任务 ID") @PathVariable String taskId) {
        TaskContext context = taskService.getTask(taskId);
        if (context == null) {
            return ResponseEntity.notFound().build();
        }

        String projectPath = context.getProjectPath();
        if (projectPath == null || projectPath.isBlank()) {
            log.warn("差异对比：项目路径为空， taskId={}", taskId);
            return ResponseEntity.ok(Map.of(
                    "taskId", taskId,
                    "error", "项目路径未设置，无法进行差异对比"
            ));
        }

        String backupDir = fileSystemAgent.getBackupDir(taskId, projectPath);

        List<Map<String, String>> diffs = diffService.diffDirectories(backupDir, projectPath);

        return ResponseEntity.ok(Map.of(
                "taskId", taskId,
                "fileCount", diffs.size(),
                "diffs", diffs
        ));
    }

    /**
     * 获取环境信息
     */
    @Operation(summary = "获取环境信息", description = "获取编译模式、Docker状态等环境信息")
    @GetMapping("/environment")
    public ResponseEntity<Map<String, Object>> getEnvironment() {
        return ResponseEntity.ok(taskService.getEnvironmentInfo());
    }

    /**
     * 获取系统资源状态
     */
    @Operation(summary = "获取系统资源状态", description = "获取CPU、内存、磁盘使用情况和告警信息")
    @GetMapping("/system/resources")
    public ResponseEntity<Map<String, Object>> getResourceStatus() {
        return ResponseEntity.ok(resourceMonitorService.getResourceStatus());
    }

    /**
     * 获取支持的工作流模式
     */
    @Operation(summary = "获取工作流模式", description = "获取所有支持的工作流模式及其描述")
    @GetMapping("/workflow/modes")
    public ResponseEntity<Object> getWorkflowModes() {
        return ResponseEntity.ok(Map.of(
                "modes", workflowCoordinatorAgent.getSupportedModes(),
                "defaultMode", workflowCoordinatorAgent.getDefaultMode()
        ));
    }

    /**
     * 用户确认（继续或取消等待中的工作流）
     */
    @Operation(summary = "用户确认", description = "对等待用户确认的任务进行确认（继续/取消）")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "确认成功"),
            @ApiResponse(responseCode = "404", description = "任务不存在或不在等待确认状态")
    })
    @PostMapping("/{taskId}/confirm")
    public ResponseEntity<Map<String, Object>> confirmTask(
            @Parameter(description = "任务ID") @PathVariable String taskId,
            @RequestBody Map<String, Object> request) {
        boolean confirmed = Boolean.TRUE.equals(request.get("confirmed"));
        boolean result = taskService.confirmTask(taskId, confirmed);

        if (!result) {
            return ResponseEntity.status(404).body(Map.of(
                    "error", "任务不存在或不在等待确认状态"
            ));
        }

        return ResponseEntity.ok(Map.of(
                "taskId", taskId,
                "confirmed", confirmed,
                "message", confirmed ? "已确认继续执行" : "已取消任务"
        ));
    }
}
