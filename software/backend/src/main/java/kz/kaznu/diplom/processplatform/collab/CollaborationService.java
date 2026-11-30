package kz.kaznu.diplom.processplatform.collab;

import kz.kaznu.diplom.processplatform.api.InvalidRequestException;
import kz.kaznu.diplom.processplatform.api.ResourceNotFoundException;
import kz.kaznu.diplom.processplatform.notification.NotificationMessage;
import kz.kaznu.diplom.processplatform.notification.NotificationService;
import kz.kaznu.diplom.processplatform.notification.NotificationType;
import kz.kaznu.diplom.processplatform.user.CurrentUser;
import kz.kaznu.diplom.processplatform.user.UserDirectory;
import org.flowable.engine.HistoryService;
import org.flowable.engine.IdentityService;
import org.flowable.engine.TaskService;
import org.flowable.engine.history.HistoricProcessInstance;
import org.flowable.engine.task.Attachment;
import org.flowable.engine.task.Comment;
import org.flowable.task.api.Task;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Comments and files of tasks, stored with the Flowable engine and shared by all steps of one instance. */
@Service
public class CollaborationService {

    private static final String COMMENT_TYPE = "comment";
    private static final int MAX_FILES_PER_INSTANCE = 30;

    private final TaskService taskService;
    private final HistoryService historyService;
    private final IdentityService identityService;
    private final TaskAccess access;
    private final UserDirectory directory;
    private final NotificationService notifications;
    private final long maxBytes;

    public CollaborationService(
            TaskService taskService,
            HistoryService historyService,
            IdentityService identityService,
            TaskAccess access,
            UserDirectory directory,
            NotificationService notifications,
            @Value("${process-platform.attachments.max-bytes:5242880}") long maxBytes) {
        this.taskService = taskService;
        this.historyService = historyService;
        this.identityService = identityService;
        this.access = access;
        this.directory = directory;
        this.notifications = notifications;
        this.maxBytes = maxBytes;
    }

    @Transactional(readOnly = true)
    public List<CommentResponse> taskComments(CurrentUser user, String taskId) {
        return comments(user, access.requireTask(user, taskId).getProcessInstanceId());
    }

    @Transactional(readOnly = true)
    public List<CommentResponse> instanceComments(CurrentUser user, String instanceId) {
        access.requireInstance(user, instanceId);
        return comments(user, instanceId);
    }

    private List<CommentResponse> comments(CurrentUser user, String instanceId) {
        Map<String, String> names = new HashMap<>();
        Map<String, String> taskNames = new HashMap<>();
        return taskService.getProcessInstanceComments(instanceId, COMMENT_TYPE).stream()
                .sorted(Comparator.comparing(Comment::getTime).thenComparing(Comment::getId))
                .map(comment -> new CommentResponse(
                        comment.getId(),
                        comment.getTaskId(),
                        taskName(comment.getTaskId(), taskNames),
                        comment.getUserId(),
                        name(user.tenantId(), comment.getUserId(), names),
                        comment.getFullMessage(),
                        comment.getTime().toInstant()))
                .toList();
    }

    @Transactional
    public CommentResponse addComment(CurrentUser user, String taskId, String text) {
        Task task = access.requireTask(user, taskId);
        Comment comment = storeComment(user, task, text.strip());
        Set<String> recipients = new LinkedHashSet<>();
        recipients.add(task.getAssignee());
        recipients.add(task.getOwner());
        HistoricProcessInstance instance = historyService.createHistoricProcessInstanceQuery()
                .processInstanceId(task.getProcessInstanceId()).singleResult();
        if (instance != null) recipients.add(instance.getStartUserId());
        recipients.remove(user.userId());
        recipients.remove(null);
        String excerpt = user.displayName() + ": "
                + (text.length() <= 200 ? text.strip() : text.substring(0, 200).strip() + "…");
        for (String recipient : recipients) {
            notifications.notifyUser(user.tenantId(), recipient, new NotificationMessage(
                    NotificationType.COMMENT_ADDED, task.getName(), excerpt, task.getId(),
                    task.getProcessInstanceId()));
        }
        return new CommentResponse(comment.getId(), task.getId(), task.getName(), user.userId(),
                user.displayName(), comment.getFullMessage(), comment.getTime().toInstant());
    }

    /** Saves a comment authored by the user, without notifications; the caller has checked the access. */
    Comment storeComment(CurrentUser user, Task task, String text) {
        identityService.setAuthenticatedUserId(user.userId());
        try {
            return taskService.addComment(task.getId(), task.getProcessInstanceId(), COMMENT_TYPE, text);
        } finally {
            identityService.setAuthenticatedUserId(null);
        }
    }

    @Transactional(readOnly = true)
    public List<AttachmentResponse> taskAttachments(CurrentUser user, String taskId) {
        return attachments(user, access.requireTask(user, taskId).getProcessInstanceId());
    }

    @Transactional(readOnly = true)
    public List<AttachmentResponse> instanceAttachments(CurrentUser user, String instanceId) {
        access.requireInstance(user, instanceId);
        return attachments(user, instanceId);
    }

    private List<AttachmentResponse> attachments(CurrentUser user, String instanceId) {
        Map<String, String> names = new HashMap<>();
        Map<String, String> taskNames = new HashMap<>();
        return taskService.getProcessInstanceAttachments(instanceId).stream()
                .sorted(Comparator.comparing(Attachment::getTime).thenComparing(Attachment::getId))
                .map(attachment -> toResponse(user, attachment, names, taskNames))
                .toList();
    }

    private AttachmentResponse toResponse(
            CurrentUser user,
            Attachment attachment,
            Map<String, String> names,
            Map<String, String> taskNames) {
        boolean generated = AttachmentFiles.isGenerated(attachment.getDescription());
        return new AttachmentResponse(
                attachment.getId(),
                attachment.getName(),
                attachment.getType(),
                AttachmentFiles.size(attachment.getDescription()),
                attachment.getTaskId(),
                taskName(attachment.getTaskId(), taskNames),
                generated ? null : name(user.tenantId(), attachment.getUserId(), names),
                attachment.getTime() == null ? null : attachment.getTime().toInstant(),
                generated,
                !generated && user.canWrite() && user.userId().equals(attachment.getUserId()));
    }

    @Transactional
    public AttachmentResponse addAttachment(CurrentUser user, String taskId, String originalName, byte[] data) {
        Task task = access.requireTask(user, taskId);
        if (data.length > maxBytes) throw new AttachmentTooLargeException(maxBytes);
        if (data.length == 0) throw new InvalidRequestException("Файл пуст.");
        String name = AttachmentFiles.cleanName(originalName);
        String contentType = AttachmentFiles.contentType(name);
        if (contentType == null) {
            throw new InvalidRequestException(
                    "Этот тип файла не поддерживается. Разрешены PDF, изображения, TXT, CSV и офисные документы.");
        }
        if (taskService.getProcessInstanceAttachments(task.getProcessInstanceId()).size() >= MAX_FILES_PER_INSTANCE) {
            throw new InvalidRequestException(
                    "У этого процесса уже " + MAX_FILES_PER_INSTANCE + " файлов, больше добавить нельзя.");
        }
        identityService.setAuthenticatedUserId(user.userId());
        try {
            Attachment attachment = taskService.createAttachment(
                    contentType, task.getId(), task.getProcessInstanceId(), name,
                    AttachmentFiles.describe(false, data.length), new ByteArrayInputStream(data));
            return toResponse(user, attachment, new HashMap<>(), new HashMap<>());
        } finally {
            identityService.setAuthenticatedUserId(null);
        }
    }

    @Transactional(readOnly = true)
    public AttachmentContent download(CurrentUser user, String attachmentId) {
        Attachment attachment = requireAttachment(user, attachmentId);
        try (InputStream content = taskService.getAttachmentContent(attachmentId)) {
            if (content == null) throw new ResourceNotFoundException("Attachment");
            return new AttachmentContent(attachment.getName(), attachment.getType(), content.readAllBytes());
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    @Transactional
    public void delete(CurrentUser user, String attachmentId) {
        Attachment attachment = requireAttachment(user, attachmentId);
        if (AttachmentFiles.isGenerated(attachment.getDescription())
                || !user.userId().equals(attachment.getUserId())) {
            throw new ResourceNotFoundException("Own attachment");
        }
        taskService.deleteAttachment(attachmentId);
    }

    private Attachment requireAttachment(CurrentUser user, String attachmentId) {
        Attachment attachment = taskService.getAttachment(attachmentId);
        if (attachment == null || attachment.getProcessInstanceId() == null) {
            throw new ResourceNotFoundException("Attachment");
        }
        access.requireInstance(user, attachment.getProcessInstanceId());
        return attachment;
    }

    private String name(String tenantId, String userId, Map<String, String> cache) {
        return userId == null ? null : cache.computeIfAbsent(userId, id -> directory.displayName(tenantId, id));
    }

    private String taskName(String taskId, Map<String, String> cache) {
        if (taskId == null) return null;
        return cache.computeIfAbsent(taskId, id -> {
            var task = historyService.createHistoricTaskInstanceQuery().taskId(id).singleResult();
            return task == null ? null : task.getName();
        });
    }
}
