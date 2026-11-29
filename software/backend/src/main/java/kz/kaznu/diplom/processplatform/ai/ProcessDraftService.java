package kz.kaznu.diplom.processplatform.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

@Service
public class ProcessDraftService {

    private static final Logger log = LoggerFactory.getLogger(ProcessDraftService.class);
    private static final int MAX_CURRENT_DSL_LENGTH = 60_000;
    private static final int MAX_CORRECTIONS_LIMIT = 5;

    private final LlmClient llm;
    private final DraftPrompts prompts;
    private final ProcessDslValidator validator;
    private final ProcessDslToBpmnTransformer transformer;
    private final BpmnToDslConverter converter;
    private final int maxCorrections;

    public ProcessDraftService(
            LlmClient llm,
            DraftPrompts prompts,
            ProcessDslValidator validator,
            ProcessDslToBpmnTransformer transformer,
            BpmnToDslConverter converter,
            AiProperties properties) {
        this.llm = llm;
        this.prompts = prompts;
        this.validator = validator;
        this.transformer = transformer;
        this.converter = converter;
        this.maxCorrections = Math.max(0, Math.min(MAX_CORRECTIONS_LIMIT, properties.maxCorrections()));
    }

    public ProcessDraftResponse generate(String description) {
        return generate(description, attempt -> { });
    }

    ProcessDraftResponse generate(String description, Consumer<DraftAttempt> observer) {
        return draftWithCorrections(prompts.generation(description), dsl -> dsl, observer);
    }

    /** Applies a chat instruction to the diagram currently open in the editor. Nothing is deployed. */
    public ProcessDraftResponse refine(ProcessRefineRequest request) {
        BpmnToDslConverter.Conversion current = converter.convert(request.bpmnXml());
        if (current.dsl().toString().length() > MAX_CURRENT_DSL_LENGTH) {
            throw new InvalidProcessDraftException("Схема слишком большая для AI-доработки.");
        }
        String payload = refinePayload(current.dsl(), request);
        String processKey = current.dsl().at("/process/key").asText();
        ProcessDraftResponse draft = draftWithCorrections(
                prompts.refinement(payload),
                dsl -> {
                    // The key identifies the deployed process: a refinement must produce a new version of it.
                    ((ObjectNode) dsl.get("process")).put("key", processKey);
                    return validator.validate(dsl.toString());
                },
                attempt -> { });
        List<String> warnings = new ArrayList<>(current.warnings());
        warnings.addAll(removalWarnings(current.dsl(), draft.dsl()));
        warnings.addAll(draft.warnings());
        return new ProcessDraftResponse(draft.dsl(), draft.bpmnXml(), warnings);
    }

    /**
     * Self-correction loop: an answer that fails validation goes back to the model together with the errors,
     * at most {@code maxCorrections} times. Provider failures are handled by {@link LlmClient}.
     */
    private ProcessDraftResponse draftWithCorrections(
            List<Map<String, String>> dialogue,
            Function<JsonNode, JsonNode> postProcess,
            Consumer<DraftAttempt> observer) {
        LlmClient.Session session = llm.newSession();
        List<Map<String, String>> messages = dialogue;
        for (int attempt = 1; ; attempt++) {
            LlmClient.Completion completion = llm.complete(session, messages);
            try {
                JsonNode dsl = postProcess.apply(validator.validate(completion.content()));
                String bpmnXml = transformer.transform(dsl);
                observer.accept(new DraftAttempt(
                        attempt, completion.provider(), completion.model(), null, session.waited()));
                List<String> warnings = new ArrayList<>(originWarnings(completion, attempt));
                warnings.addAll(transformer.warnings(dsl));
                return new ProcessDraftResponse(dsl, bpmnXml, warnings);
            } catch (InvalidProcessDraftException exception) {
                observer.accept(new DraftAttempt(
                        attempt, completion.provider(), completion.model(), exception.getMessage(), session.waited()));
                log.info("AI draft attempt {} from {} is invalid: {}",
                        attempt, completion.provider(), exception.getMessage());
                if (attempt > maxCorrections || session.expired()) {
                    throw new InvalidProcessDraftException(
                            "The AI draft is still invalid after %d attempt(s). Last errors: %s"
                                    .formatted(attempt, exception.getMessage()),
                            exception);
                }
                messages = prompts.correction(
                        dialogue, completion.content(), exception.getMessage(), completion.truncated());
            }
        }
    }

    private List<String> originWarnings(LlmClient.Completion completion, int attempt) {
        List<String> warnings = new ArrayList<>();
        if (!completion.provider().equals(llm.providerNames().get(0))) {
            warnings.add("Черновик создан запасным AI-провайдером «" + completion.provider() + "» (модель "
                    + completion.model() + "): основной провайдер не ответил.");
        }
        if (attempt > 1) {
            warnings.add("AI исправил черновик после ошибок проверки (попытка " + attempt + ").");
        }
        return warnings;
    }

    /** Everything supplied by the client travels as one JSON data document, including the chat history. */
    private static String refinePayload(JsonNode currentDsl, ProcessRefineRequest request) {
        ObjectNode payload = JsonNodeFactory.instance.objectNode();
        payload.set("currentProcess", currentDsl);
        ArrayNode history = payload.putArray("history");
        if (request.history() != null) {
            request.history().forEach(turn -> history.addObject()
                    .put("role", turn.role())
                    .put("content", turn.content()));
        }
        payload.put("instruction", request.instruction());
        return payload.toString();
    }

    private static List<String> removalWarnings(JsonNode before, JsonNode after) {
        List<String> warnings = new ArrayList<>();
        addRemoved(warnings, before.path("elements"), after.path("elements"), "name", "AI удалил элемент");
        addRemoved(warnings, before.path("fields"), after.path("fields"), "label", "AI удалил поле формы");
        return warnings;
    }

    private static void addRemoved(
            List<String> warnings, JsonNode before, JsonNode after, String labelKey, String prefix) {
        Set<String> remaining = new HashSet<>();
        after.forEach(item -> remaining.add(item.path("id").asText()));
        for (JsonNode item : before) {
            if (!remaining.contains(item.path("id").asText())) {
                warnings.add(prefix + " «" + item.path(labelKey).asText() + "». Убедитесь, что это ожидалось.");
            }
        }
    }
}
