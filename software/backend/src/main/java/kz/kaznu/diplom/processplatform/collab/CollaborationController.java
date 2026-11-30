package kz.kaznu.diplom.processplatform.collab;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import kz.kaznu.diplom.processplatform.user.CurrentUser;
import kz.kaznu.diplom.processplatform.user.CurrentUserResolver;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Delegation, comments and attachments. */
@RestController
@RequestMapping("/api/v1")
public class CollaborationController {

    public record CommentRequest(@NotBlank @Size(max = 2000) String text) {
    }

    public record DelegateRequest(@NotBlank @Size(max = 255) String userId, @Size(max = 1000) String comment) {
    }

    public record ReturnRequest(@Size(max = 1000) String comment) {
    }

    private static final String WRITE = "hasAuthority('SCOPE_process:write')";

    private final CollaborationService collaboration;
    private final DelegationService delegation;
    private final CurrentUserResolver users;

    public CollaborationController(
            CollaborationService collaboration,
            DelegationService delegation,
            CurrentUserResolver users) {
        this.collaboration = collaboration;
        this.delegation = delegation;
        this.users = users;
    }

    @PostMapping("/tasks/{taskId}/delegate")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize(WRITE)
    public void delegate(
            Authentication authentication,
            @PathVariable String taskId,
            @Valid @RequestBody DelegateRequest request) {
        delegation.delegate(users.resolve(authentication), taskId, request.userId(), request.comment());
    }

    @PostMapping("/tasks/{taskId}/return")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize(WRITE)
    public void giveBack(
            Authentication authentication,
            @PathVariable String taskId,
            @Valid @RequestBody ReturnRequest request) {
        delegation.giveBack(users.resolve(authentication), taskId, request.comment());
    }

    @GetMapping("/tasks/{taskId}/comments")
    public List<CommentResponse> taskComments(Authentication authentication, @PathVariable String taskId) {
        return collaboration.taskComments(users.resolve(authentication), taskId);
    }

    @PostMapping("/tasks/{taskId}/comments")
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(WRITE)
    public CommentResponse addComment(
            Authentication authentication,
            @PathVariable String taskId,
            @Valid @RequestBody CommentRequest request) {
        return collaboration.addComment(users.resolve(authentication), taskId, request.text());
    }

    @GetMapping("/tasks/{taskId}/attachments")
    public List<AttachmentResponse> taskAttachments(Authentication authentication, @PathVariable String taskId) {
        return collaboration.taskAttachments(users.resolve(authentication), taskId);
    }

    @PostMapping(path = "/tasks/{taskId}/attachments", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    @PreAuthorize(WRITE)
    public AttachmentResponse upload(
            Authentication authentication,
            @PathVariable String taskId,
            @RequestPart("file") MultipartFile file) {
        CurrentUser user = users.resolve(authentication);
        try {
            return collaboration.addAttachment(user, taskId, file.getOriginalFilename(), file.getBytes());
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    @GetMapping("/process-instances/{instanceId}/comments")
    public List<CommentResponse> instanceComments(
            Authentication authentication, @PathVariable String instanceId) {
        return collaboration.instanceComments(users.resolve(authentication), instanceId);
    }

    @GetMapping("/process-instances/{instanceId}/attachments")
    public List<AttachmentResponse> instanceAttachments(
            Authentication authentication, @PathVariable String instanceId) {
        return collaboration.instanceAttachments(users.resolve(authentication), instanceId);
    }

    @GetMapping("/attachments/{attachmentId}/content")
    public ResponseEntity<byte[]> download(Authentication authentication, @PathVariable String attachmentId) {
        AttachmentContent content = collaboration.download(users.resolve(authentication), attachmentId);
        return ResponseEntity.ok()
                // Always a download: uploaded files are never rendered by the browser on the platform's origin.
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                        .filename(content.name(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.parseMediaType(content.contentType()))
                .body(content.data());
    }

    @DeleteMapping("/attachments/{attachmentId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @PreAuthorize(WRITE)
    public void delete(Authentication authentication, @PathVariable String attachmentId) {
        collaboration.delete(users.resolve(authentication), attachmentId);
    }
}
