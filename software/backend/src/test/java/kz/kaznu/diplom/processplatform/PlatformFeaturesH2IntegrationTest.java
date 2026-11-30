package kz.kaznu.diplom.processplatform;

import kz.kaznu.diplom.processplatform.api.InvalidRequestException;
import kz.kaznu.diplom.processplatform.api.ResourceNotFoundException;
import kz.kaznu.diplom.processplatform.api.dto.DeployProcessRequest;
import kz.kaznu.diplom.processplatform.api.dto.StartProcessRequest;
import kz.kaznu.diplom.processplatform.api.dto.TaskResponse;
import kz.kaznu.diplom.processplatform.billing.BillingService;
import kz.kaznu.diplom.processplatform.billing.ForbiddenOperationException;
import kz.kaznu.diplom.processplatform.billing.Plan;
import kz.kaznu.diplom.processplatform.billing.PlanLimitException;
import kz.kaznu.diplom.processplatform.collab.AttachmentResponse;
import kz.kaznu.diplom.processplatform.collab.AttachmentTooLargeException;
import kz.kaznu.diplom.processplatform.collab.CollaborationService;
import kz.kaznu.diplom.processplatform.collab.DelegationService;
import kz.kaznu.diplom.processplatform.escalation.EscalationService;
import kz.kaznu.diplom.processplatform.notification.NotificationResponse;
import kz.kaznu.diplom.processplatform.notification.NotificationService;
import kz.kaznu.diplom.processplatform.service.ProcessDefinitionService;
import kz.kaznu.diplom.processplatform.service.ProcessInstanceService;
import kz.kaznu.diplom.processplatform.service.ProcessTaskService;
import kz.kaznu.diplom.processplatform.user.CurrentUser;
import kz.kaznu.diplom.processplatform.user.PreferenceService;
import kz.kaznu.diplom.processplatform.user.Preferences;
import kz.kaznu.diplom.processplatform.user.ProfileService;
import kz.kaznu.diplom.processplatform.user.UserDirectory;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.TaskService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.security.oauth2.jwt.JwtDecoder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:platform-features-test;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "process-platform.escalation.enabled=false",
        "process-platform.attachments.max-bytes=1024"
})
class PlatformFeaturesH2IntegrationTest {

    @MockBean
    JwtDecoder jwtDecoder;

    @Autowired ProcessDefinitionService definitions;
    @Autowired ProcessInstanceService instances;
    @Autowired ProcessTaskService tasks;
    @Autowired NotificationService notifications;
    @Autowired EscalationService escalation;
    @Autowired DelegationService delegation;
    @Autowired CollaborationService collaboration;
    @Autowired UserDirectory directory;
    @Autowired PreferenceService preferences;
    @Autowired ProfileService profiles;
    @Autowired BillingService billing;
    @Autowired TaskService flowableTasks;
    @Autowired RuntimeService runtime;

    private CurrentUser user(String tenant, String id, String... groups) {
        CurrentUser user = new CurrentUser(tenant, id, id, "Name " + id, id + "@example.local",
                List.of(groups), true, false);
        directory.record(user);
        return user;
    }

    private static String process(String key, String body) {
        return """
                <?xml version="1.0" encoding="UTF-8"?>
                <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"
                             xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                             xmlns:flowable="http://flowable.org/bpmn" targetNamespace="urn:test">
                  <process id="%s" name="%s" isExecutable="true">
                    <startEvent id="s" flowable:initiator="initiator"/>
                    %s
                    <endEvent id="e"/>
                  </process>
                </definitions>
                """.formatted(key, key, body);
    }

    private static String flows(String... chain) {
        StringBuilder xml = new StringBuilder();
        for (int i = 1; i < chain.length; i++) {
            xml.append("<sequenceFlow id=\"f").append(i).append("\" sourceRef=\"").append(chain[i - 1])
                    .append("\" targetRef=\"").append(chain[i]).append("\"/>");
        }
        return xml.toString();
    }

    private String start(String tenant, String starter, String key, String body, Map<String, Object> variables) {
        definitions.deploy(tenant, new DeployProcessRequest(key, key, process(key, body)));
        return instances.start(tenant, starter, key, new StartProcessRequest(null, variables)).id();
    }

    private TaskResponse onlyTask(CurrentUser user) {
        List<TaskResponse> items = tasks.listAssigned(user.tenantId(), user.userId(), user.groups(), 0, 20).items();
        assertEquals(1, items.size());
        return items.get(0);
    }

    private List<NotificationResponse> inbox(CurrentUser user) {
        return notifications.list(user.tenantId(), user.userId(), user.groups(), 50).items();
    }

    private static List<String> types(List<NotificationResponse> items) {
        return items.stream().map(NotificationResponse::type).toList();
    }

    @Test
    void notifiesAssigneeAndGroupOfNewTasks() {
        CurrentUser alice = user("t-notify", "alice");
        CurrentUser bob = user("t-notify", "bob", "reviewers");
        CurrentUser carol = user("t-notify", "carol", "managers");
        CurrentUser stranger = user("t-other", "bob", "reviewers");
        start("t-notify", "alice", "notifyFlow",
                "<userTask id=\"a\" name=\"Own\" flowable:assignee=\"${initiator}\"/>"
                        + "<userTask id=\"g\" name=\"Group\" flowable:candidateGroups=\"reviewers\"/>"
                        + flows("s", "a", "g", "e"), Map.of());

        assertEquals(List.of("TASK_ASSIGNED"), types(inbox(alice)));
        assertTrue(inbox(bob).isEmpty());

        tasks.completeAssigned("t-notify", "alice", onlyTask(alice).id(), Map.of());
        assertEquals(List.of("TASK_AVAILABLE"), types(inbox(bob)));
        assertTrue(inbox(carol).isEmpty());
        assertTrue(inbox(stranger).isEmpty());

        assertEquals(1, notifications.list("t-notify", "bob", bob.groups(), 50).unreadCount());
        long id = inbox(bob).get(0).id();
        notifications.markRead("t-notify", "carol", carol.groups(), List.of(id)); // not visible to carol
        assertFalse(inbox(bob).get(0).read());
        notifications.markRead("t-notify", "bob", bob.groups(), null);
        notifications.markRead("t-notify", "bob", bob.groups(), List.of(id)); // idempotent
        assertTrue(inbox(bob).get(0).read());
        assertEquals(0, notifications.list("t-notify", "bob", bob.groups(), 50).unreadCount());

        preferences.save("t-notify", "bob", new Preferences("en", true, List.of("TASK_AVAILABLE")));
        assertTrue(inbox(bob).isEmpty());
        assertEquals(0, notifications.list("t-notify", "bob", bob.groups(), 50).unreadCount());
    }

    @Test
    void remindsOnceAndEscalatesToGroupAndUser() {
        CurrentUser alice = user("t-sla", "alice");
        CurrentUser dean = user("t-sla", "dean", "deans");
        String due = "flowable:dueDate=\"2020-01-01T00:00:00\"";
        start("t-sla", "alice", "groupEscalation",
                "<userTask id=\"t\" name=\"Late\" flowable:assignee=\"${initiator}\" " + due
                        + " flowable:escalationGroup=\"deans\"/>" + flows("s", "t", "e"), Map.of());
        assertFalse(onlyTask(alice).escalated());

        escalation.run(Instant.now());
        escalation.run(Instant.now());

        TaskResponse escalated = onlyTask(dean);
        assertTrue(escalated.escalated());
        assertTrue(escalated.claimable());
        assertEquals(List.of("deans"), escalated.candidateGroups());
        assertTrue(tasks.listAssigned("t-sla", "alice", List.of(), 0, 20).items().isEmpty());
        assertEquals(List.of("TASK_ESCALATED", "TASK_OVERDUE", "TASK_ASSIGNED"), types(inbox(alice)));
        assertEquals(List.of("TASK_ESCALATED"), types(inbox(dean)));
        tasks.claim("t-sla", "dean", dean.groups(), escalated.id());
        escalation.run(Instant.now()); // never escalated twice
        assertEquals("dean", onlyTask(dean).assignee());

        start("t-sla-user", "alice", "userEscalation",
                "<userTask id=\"t\" name=\"Late\" flowable:assignee=\"${initiator}\" " + due
                        + " flowable:escalationUser=\"boss\" flowable:escalateAfter=\"PT1H\"/>"
                        + flows("s", "t", "e"), Map.of());
        // Before the escalation delay has passed only the reminder is sent.
        Instant dueInstant = flowableTasks.createTaskQuery().taskTenantId("t-sla-user").singleResult()
                .getDueDate().toInstant();
        escalation.run(dueInstant.plus(30, ChronoUnit.MINUTES));
        assertEquals("alice", flowableTasks.createTaskQuery().taskTenantId("t-sla-user").singleResult().getAssignee());
        escalation.run(dueInstant.plus(61, ChronoUnit.MINUTES));
        assertEquals("boss", flowableTasks.createTaskQuery().taskTenantId("t-sla-user").singleResult().getAssignee());
    }

    @Test
    void delegatesAndReturnsTask() {
        CurrentUser alice = user("t-delegate", "alice");
        CurrentUser bob = user("t-delegate", "bob");
        user("t-foreign", "mallory");
        String instance = start("t-delegate", "starter", "delegateFlow",
                "<userTask id=\"t\" name=\"Work\" flowable:assignee=\"alice\"/>" + flows("s", "t", "e"), Map.of());
        String taskId = onlyTask(alice).id();

        assertThrows(InvalidRequestException.class, () -> delegation.delegate(alice, taskId, "mallory", null));
        assertThrows(InvalidRequestException.class, () -> delegation.delegate(alice, taskId, "alice", null));
        assertThrows(InvalidRequestException.class, () -> delegation.delegate(alice, taskId, "nobody", null));
        assertThrows(ResourceNotFoundException.class, () -> delegation.delegate(bob, taskId, "alice", null));
        assertThrows(InvalidRequestException.class, () -> delegation.giveBack(alice, taskId, null));

        delegation.delegate(alice, taskId, "bob", "Пожалуйста, проверь");
        TaskResponse delegated = onlyTask(bob);
        assertEquals("alice", delegated.owner());
        assertEquals("Name alice", delegated.ownerName());
        assertEquals("RUNNING", instances.get("t-delegate", "alice", instance).status());
        assertEquals("Пожалуйста, проверь", collaboration.taskComments(bob, taskId).get(0).text());
        assertTrue(types(inbox(bob)).contains("TASK_DELEGATED"));

        delegation.giveBack(bob, taskId, null);
        assertNull(onlyTask(alice).owner());
        assertTrue(types(inbox(alice)).contains("TASK_RETURNED"));

        delegation.delegate(alice, taskId, "bob", null);
        tasks.completeAssigned("t-delegate", "bob", taskId, Map.of());
        assertEquals("COMPLETED", instances.get("t-delegate", "alice", instance).status());
    }

    @Test
    void keepsCommentsAndAttachmentsWithinTheProcess() {
        CurrentUser starter = user("t-files", "starter");
        CurrentUser worker = user("t-files", "worker", "reviewers");
        CurrentUser outsider = user("t-files", "outsider", "managers");
        CurrentUser foreign = user("t-files-other", "worker", "reviewers");
        String instance = start("t-files", "starter", "filesFlow",
                "<userTask id=\"a\" name=\"Review\" flowable:candidateGroups=\"reviewers\"/>"
                        + "<userTask id=\"b\" name=\"Finish\" flowable:assignee=\"worker\"/>"
                        + flows("s", "a", "b", "e"), Map.of());
        String taskId = onlyTask(worker).id();

        assertTrue(collaboration.taskComments(worker, taskId).isEmpty()); // candidates may read
        tasks.claim("t-files", "worker", worker.groups(), taskId);
        collaboration.addComment(worker, taskId, "Первый комментарий");
        byte[] data = "hello".getBytes(StandardCharsets.UTF_8);
        AttachmentResponse file = collaboration.addAttachment(worker, taskId, "..\\path/Отчёт.txt", data);
        assertEquals("Отчёт.txt", file.name());
        assertEquals("text/plain", file.contentType());
        assertEquals(5, file.size());
        assertTrue(file.deletable());
        assertEquals("Name worker", file.uploadedByName());
        assertTrue(types(inbox(starter)).contains("COMMENT_ADDED"));

        assertThrows(InvalidRequestException.class,
                () -> collaboration.addAttachment(worker, taskId, "evil.html", data));
        assertThrows(InvalidRequestException.class,
                () -> collaboration.addAttachment(worker, taskId, "empty.txt", new byte[0]));
        assertThrows(AttachmentTooLargeException.class,
                () -> collaboration.addAttachment(worker, taskId, "big.txt", new byte[2000]));
        for (CurrentUser other : List.of(outsider, foreign)) {
            assertThrows(ResourceNotFoundException.class, () -> collaboration.taskComments(other, taskId));
            assertThrows(ResourceNotFoundException.class, () -> collaboration.addComment(other, taskId, "x"));
            assertThrows(ResourceNotFoundException.class, () -> collaboration.instanceAttachments(other, instance));
            assertThrows(ResourceNotFoundException.class, () -> collaboration.download(other, file.id()));
            assertThrows(ResourceNotFoundException.class, () -> collaboration.delete(other, file.id()));
        }
        assertThrows(ResourceNotFoundException.class, () -> collaboration.delete(starter, file.id()));

        // The next step and the starter after completion still see everything.
        tasks.completeAssigned("t-files", "worker", taskId, Map.of());
        String second = onlyTask(worker).id();
        assertEquals("Review", collaboration.taskComments(worker, second).get(0).taskName());
        tasks.completeAssigned("t-files", "worker", second, Map.of());
        assertEquals(1, collaboration.instanceComments(starter, instance).size());
        assertArrayEquals(data, collaboration.download(starter, file.id()).data());
        collaboration.delete(worker, file.id());
        assertTrue(collaboration.instanceAttachments(starter, instance).isEmpty());
    }

    @Test
    void automaticStepsCheckNotifyAndGenerateDocument() throws IOException {
        CurrentUser student = user("t-auto", "student");
        CurrentUser dean = user("t-auto", "dean", "deans");
        String step = "<serviceTask id=\"%s\" name=\"%s\" flowable:delegateExpression=\"${platformAutoStep}\" %s/>";
        String body = step.formatted("check", "Check",
                "flowable:autoAction=\"check\" flowable:autoRequired=\"place,missing\" flowable:autoResultVariable=\"dataOk\"")
                + step.formatted("tell", "Tell", "flowable:autoAction=\"notify\" flowable:autoRecipient=\"group:deans\" "
                + "flowable:autoTitle=\"Заявка {place}\" flowable:autoMessage=\"ok={dataOk} {unset}\"")
                + "<userTask id=\"t\" name=\"Утвердить деканом\" flowable:assignee=\"dean\"/>"
                + step.formatted("pdf", "Pdf", "flowable:autoAction=\"document\" flowable:autoDocument=\"studyCertificate\"")
                + flows("s", "check", "tell", "t", "pdf", "e");
        String instance = start("t-auto", "student", "autoFlow", body,
                Map.of("place", "Посольство", "fullName", "Әлия Қайратқызы Ұлықбек 中"));

        assertEquals(false, runtime.getVariable(instance, "dataOk"));
        assertEquals("missing", runtime.getVariable(instance, "checkMessage"));
        NotificationResponse message = inbox(dean).stream()
                .filter(item -> item.type().equals("PROCESS_MESSAGE")).findFirst().orElseThrow();
        assertEquals("Заявка Посольство", message.subject());
        assertEquals("ok=false ", message.message());

        tasks.completeAssigned("t-auto", "dean", onlyTask(dean).id(), Map.of());
        assertEquals("COMPLETED", instances.get("t-auto", "student", instance).status());
        AttachmentResponse document = collaboration.instanceAttachments(student, instance).get(0);
        assertTrue(document.generated());
        assertFalse(document.deletable());
        assertEquals("application/pdf", document.contentType());
        assertTrue(document.name().startsWith("Справка об обучении"));
        assertTrue(types(inbox(student)).contains("DOCUMENT_READY"));
        byte[] pdf = collaboration.download(student, document.id()).data();
        assertEquals(document.size(), pdf.length);
        try (PDDocument parsed = Loader.loadPDF(pdf)) {
            // Long lines wrap, so compare with the line breaks removed.
            String text = new PDFTextStripper().getText(parsed).replaceAll("\\s+", " ");
            assertTrue(text.contains("СПРАВКА ОБ ОБУЧЕНИИ"), text);
            assertTrue(text.contains("Әлия Қайратқызы Ұлықбек ?"), text);
            assertTrue(text.contains("Посольство"), text);
            assertTrue(text.contains("Name dean"), text);
            assertTrue(text.contains("не имеет юридической силы"), text);
        }
        Path sample = Path.of("target", "sample-certificate.pdf");
        Files.createDirectories(sample.getParent());
        Files.write(sample, pdf);
    }

    @Test
    void studyCertificateTemplateRunsToADocument() throws IOException {
        Path template = Path.of("..", "frontend", "src", "templates", "studyCertificate.bpmn");
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.exists(template));
        CurrentUser student = user("t-cert", "student");
        CurrentUser staff = user("t-cert", "staff", "methodists", "deans");
        definitions.deploy("t-cert", new DeployProcessRequest(
                "studyCertificate", "Справка об обучении", Files.readString(template)));
        String approved = instances.start("t-cert", "student", "studyCertificate",
                new StartProcessRequest(null, Map.of())).id();
        tasks.completeAssigned("t-cert", "student", onlyTask(student).id(),
                Map.of("fullName", "Студент", "place", "Банк"));
        String methodist = onlyTask(staff).id();
        tasks.claim("t-cert", "staff", staff.groups(), methodist);
        tasks.completeAssigned("t-cert", "staff", methodist, Map.of("approved", true));
        String dean = onlyTask(staff).id();
        tasks.claim("t-cert", "staff", staff.groups(), dean);
        tasks.completeAssigned("t-cert", "staff", dean, Map.of("deanApproved", true));
        assertEquals(1, collaboration.instanceAttachments(student, approved).size());

        instances.start("t-cert", "student", "studyCertificate", new StartProcessRequest(null, Map.of()));
        tasks.completeAssigned("t-cert", "student", onlyTask(student).id(),
                Map.of("fullName", "Студент", "place", "Банк"));
        String rejected = onlyTask(staff).id();
        tasks.claim("t-cert", "staff", staff.groups(), rejected);
        tasks.completeAssigned("t-cert", "staff", rejected, Map.of("approved", false));
        NotificationResponse refusal = inbox(student).stream()
                .filter(item -> item.type().equals("PROCESS_MESSAGE")).findFirst().orElseThrow();
        assertEquals("Методист отклонил заявку. ", refusal.message());
    }

    @Test
    void expressionsCannotReachSpringBeans() {
        definitions.deploy("t-sandbox", new DeployProcessRequest("sandbox", "sandbox", process("sandbox",
                "<userTask id=\"t\" flowable:assignee=\"${environment.activeProfiles}\"/>" + flows("s", "t", "e"))));
        assertThrows(org.flowable.common.engine.api.FlowableException.class,
                () -> instances.start("t-sandbox", "x", "sandbox", new StartProcessRequest(null, Map.of())));
    }

    @Test
    void profileCountsOnlyOwnDataOfTheTenant() {
        CurrentUser me = user("t-profile", "me", "reviewers");
        CurrentUser twin = user("t-profile-other", "me", "reviewers");
        String body = "<userTask id=\"a\" flowable:assignee=\"me\" flowable:dueDate=\"2020-01-01T00:00:00\"/>"
                + "<userTask id=\"g\" flowable:candidateGroups=\"reviewers\"/>" + flows("s", "a", "g", "e");
        start("t-profile", "me", "profileFlow", body, Map.of());
        tasks.completeAssigned("t-profile", "me", onlyTask(me).id(), Map.of());
        instances.start("t-profile", "me", "profileFlow", new StartProcessRequest("second", Map.of()));
        start("t-profile-other", "me", "profileFlow", body, Map.of());

        var stats = profiles.profile(me).stats();
        assertEquals(1, stats.openTasks());
        assertEquals(1, stats.overdueTasks());
        assertEquals(1, stats.availableTasks());
        assertEquals(1, stats.completedTasks());
        assertEquals(2, stats.runningProcesses());
        assertEquals(0, stats.finishedProcesses());
        assertEquals(2, profiles.ownProcesses(me, 20).size());
        assertEquals(0, profiles.profile(twin).stats().completedTasks());
        assertEquals(1, profiles.ownProcesses(twin, 20).size());
    }

    @Test
    void tariffLimitsProcessesAiGenerationsAndSeats() {
        String tenant = "t-billing";
        String body = "<userTask id=\"t\" flowable:assignee=\"x\"/>" + flows("s", "t", "e");
        for (int i = 0; i < Plan.FREE.maxProcesses(); i++) {
            definitions.deploy(tenant, new DeployProcessRequest("p" + i, "p", process("p" + i, body)));
        }
        assertThrows(PlanLimitException.class, () -> definitions.deploy(
                tenant, new DeployProcessRequest("extra", "p", process("extra", body))));
        definitions.deploy(tenant, new DeployProcessRequest("p0", "p", process("p0", body))); // new version

        String last = null;
        for (int i = 0; i < Plan.FREE.maxAiGenerations(); i++) last = billing.reserveAiGeneration(tenant);
        assertThrows(PlanLimitException.class, () -> billing.reserveAiGeneration(tenant));
        billing.release(last);
        billing.reserveAiGeneration(tenant);
        billing.reserveAiGeneration("t-billing-other"); // counted per tenant

        for (int i = 0; i <= Plan.FREE.maxUsers(); i++) user(tenant, "u" + i);
        billing.requireSeat(tenant, "u0");
        assertThrows(PlanLimitException.class, () -> billing.requireSeat(tenant, "u" + Plan.FREE.maxUsers()));

        CurrentUser member = user(tenant, "u1");
        assertThrows(ForbiddenOperationException.class, () -> billing.changePlan(member, Plan.PRO));
        CurrentUser admin = new CurrentUser(tenant, "u0", "u0", "u0", "", List.of(), true, true);
        billing.changePlan(admin, Plan.PRO);
        assertEquals(Plan.PRO, billing.plan(tenant));
        assertEquals(Plan.FREE, billing.plan("t-billing-other"));
        definitions.deploy(tenant, new DeployProcessRequest("extra", "p", process("extra", body)));
        billing.requireSeat(tenant, "u" + Plan.FREE.maxUsers());
        billing.reserveAiGeneration(tenant);

        var overview = billing.overview(admin);
        assertEquals(Plan.FREE.maxProcesses() + 1, overview.usage().processes());
        assertEquals(Plan.FREE.maxUsers() + 1, overview.usage().users());
        assertEquals(Plan.FREE.maxAiGenerations() + 1, overview.usage().aiGenerations());
        assertTrue(overview.demoPayment());
    }
}
