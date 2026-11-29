package kz.kaznu.diplom.processplatform.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.networknt.schema.JsonSchema;
import com.networknt.schema.JsonSchemaFactory;
import com.networknt.schema.SpecVersion;
import com.networknt.schema.ValidationMessage;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

@Component
public class ProcessDslValidator {

    private static final String START = "startEvent";
    private static final String TASK = "userTask";
    private static final String GATEWAY = "exclusiveGateway";
    private static final String END = "endEvent";
    private static final Pattern SAFE_CONDITION = Pattern.compile(
            "^\\$\\{[A-Za-z][A-Za-z0-9_]*\\s*(==|!=|>=|<=|>|<)\\s*"
                    + "(true|false|-?(?:0|[1-9]\\d*)(?:\\.\\d+)?|'[A-Za-z0-9 _.-]{0,120}'|\"[A-Za-z0-9 _.-]{0,120}\")}$");

    private final ObjectMapper objectMapper;
    private final JsonSchema schema;

    public ProcessDslValidator(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        try (InputStream input = new ClassPathResource("schemas/process-dsl.schema.json").getInputStream()) {
            JsonSchemaFactory factory = JsonSchemaFactory.getInstance(SpecVersion.VersionFlag.V202012);
            this.schema = factory.getSchema(objectMapper.readTree(input));
        } catch (IOException exception) {
            throw new IllegalStateException("Could not load the process DSL JSON Schema.", exception);
        }
    }

    public JsonNode validate(String dslJson) {
        final JsonNode dsl;
        try {
            dsl = objectMapper.readTree(dslJson);
        } catch (IOException exception) {
            throw new InvalidProcessDraftException("AI provider returned invalid JSON.", exception);
        }

        Set<ValidationMessage> schemaErrors = schema.validate(dsl);
        if (!schemaErrors.isEmpty()) {
            throw new InvalidProcessDraftException(
                    "Generated DSL does not match the process schema: "
                            + String.join("; ", schemaErrors.stream()
                            .limit(8)
                            .map(ValidationMessage::getMessage)
                            .toList()));
        }
        validateSemantics(dsl);
        return dsl;
    }

    private void validateSemantics(JsonNode dsl) {
        List<String> errors = new ArrayList<>();
        Map<String, JsonNode> elements = new HashMap<>();
        Set<String> allIds = new HashSet<>();

        collectIds(dsl.path("roles"), allIds, "role", errors);
        collectIds(dsl.path("fields"), allIds, "field", errors);
        for (JsonNode field : dsl.path("fields")) {
            String fieldId = field.path("id").asText();
            if (field.has("minLength") && field.has("maxLength")
                    && field.path("minLength").asInt() > field.path("maxLength").asInt()) {
                errors.add("Field " + fieldId + " has minLength greater than maxLength.");
            }
            if (field.has("minimum") && field.has("maximum")
                    && field.path("minimum").asDouble() > field.path("maximum").asDouble()) {
                errors.add("Field " + fieldId + " has minimum greater than maximum.");
            }
        }
        JsonNode elementArray = dsl.path("elements");
        for (JsonNode element : elementArray) {
            String id = element.path("id").asText();
            if (!allIds.add(id)) {
                errors.add("Duplicate identifier: " + id);
            }
            elements.put(id, element);
        }

        Set<String> roleIds = idsOf(dsl.path("roles"));
        Set<String> fieldIds = idsOf(dsl.path("fields"));
        List<JsonNode> starts = nodesOfType(elementArray, START);
        List<JsonNode> ends = nodesOfType(elementArray, END);
        if (starts.size() != 1) errors.add("Process must have exactly one start event.");
        if (ends.isEmpty()) errors.add("Process must have at least one end event.");

        Map<String, List<String>> outgoing = new HashMap<>();
        Map<String, List<String>> incoming = new HashMap<>();
        Map<String, JsonNode> flows = new HashMap<>();
        for (JsonNode element : elementArray) {
            String id = element.path("id").asText();
            outgoing.put(id, new ArrayList<>());
            incoming.put(id, new ArrayList<>());
            String type = element.path("type").asText();
            if (TASK.equals(type)) {
                String roleRef = element.path("roleRef").asText();
                if (!roleIds.contains(roleRef)) errors.add("Task " + id + " refers to unknown role " + roleRef + ".");
                for (JsonNode fieldRef : element.path("formFieldRefs")) {
                    if (!fieldIds.contains(fieldRef.asText())) {
                        errors.add("Task " + id + " refers to unknown field " + fieldRef.asText() + ".");
                    }
                }
            }
        }

        for (JsonNode flow : dsl.path("flows")) {
            String id = flow.path("id").asText();
            if (!allIds.add(id)) errors.add("Duplicate identifier: " + id);
            flows.put(id, flow);
            String source = flow.path("sourceRef").asText();
            String target = flow.path("targetRef").asText();
            String condition = flow.path("conditionExpression").asText();
            if (!condition.isBlank() && !SAFE_CONDITION.matcher(condition).matches()) {
                errors.add("Flow " + id + " condition is outside the safe comparison expression subset.");
            }
            if (!elements.containsKey(source)) errors.add("Flow " + id + " has unknown source " + source + ".");
            if (!elements.containsKey(target)) errors.add("Flow " + id + " has unknown target " + target + ".");
            if (source.equals(target)) errors.add("Flow " + id + " cannot connect an element to itself.");
            if (elements.containsKey(source) && elements.containsKey(target)) {
                outgoing.get(source).add(id);
                incoming.get(target).add(id);
            }
        }

        if (starts.size() == 1) {
            String startId = starts.get(0).path("id").asText();
            if (!incoming.get(startId).isEmpty()) errors.add("Start event cannot have incoming flows.");
            if (outgoing.get(startId).isEmpty()) errors.add("Start event must have an outgoing flow.");
        }
        for (JsonNode end : ends) {
            String endId = end.path("id").asText();
            if (!outgoing.get(endId).isEmpty()) errors.add("End event " + endId + " cannot have outgoing flows.");
        }
        for (JsonNode element : elementArray) {
            String id = element.path("id").asText();
            String type = element.path("type").asText();
            if (TASK.equals(type) && (incoming.get(id).size() != 1 || outgoing.get(id).size() != 1)) {
                errors.add("User task " + id + " must have exactly one incoming and one outgoing flow.");
            } else if (GATEWAY.equals(type)) {
                if (incoming.get(id).size() != 1 || outgoing.get(id).size() < 2) {
                    errors.add("Exclusive gateway " + id + " must have one incoming and at least two outgoing flows.");
                }
                validateGateway(element, outgoing.get(id), flows, errors);
            }
        }

        if (starts.size() == 1 && !ends.isEmpty()) {
            validateAcyclicAndConnected(starts.get(0).path("id").asText(), elements, flows, errors);
        }
        if (!errors.isEmpty()) {
            throw new InvalidProcessDraftException(String.join(" ", errors.stream().limit(12).toList()));
        }
    }

    private static void collectIds(JsonNode values, Set<String> allIds, String kind, List<String> errors) {
        for (JsonNode value : values) {
            String id = value.path("id").asText();
            if (!allIds.add(id)) errors.add("Duplicate " + kind + " identifier: " + id);
        }
    }

    private static Set<String> idsOf(JsonNode values) {
        Set<String> ids = new HashSet<>();
        for (JsonNode value : values) ids.add(value.path("id").asText());
        return ids;
    }

    private static List<JsonNode> nodesOfType(JsonNode values, String type) {
        List<JsonNode> result = new ArrayList<>();
        for (JsonNode value : values) {
            if (type.equals(value.path("type").asText())) result.add(value);
        }
        return result;
    }

    private static void validateGateway(
            JsonNode gateway,
            List<String> outgoingFlowIds,
            Map<String, JsonNode> flows,
            List<String> errors) {
        String gatewayId = gateway.path("id").asText();
        String defaultFlowRef = gateway.path("defaultFlowRef").asText();
        if (defaultFlowRef.isBlank()) {
            errors.add("Gateway " + gatewayId + " must declare a defaultFlowRef.");
        } else if (!outgoingFlowIds.contains(defaultFlowRef)) {
            errors.add("Gateway " + gatewayId + " defaultFlowRef must reference one of its outgoing flows.");
        }
        for (String flowId : outgoingFlowIds) {
            JsonNode flow = flows.get(flowId);
            boolean isDefault = flowId.equals(defaultFlowRef);
            boolean hasCondition = !flow.path("conditionExpression").asText().isBlank();
            if (isDefault && hasCondition) {
                errors.add("Default flow " + flowId + " must not have a condition expression.");
            } else if (!isDefault && !hasCondition) {
                errors.add("Gateway flow " + flowId + " must have a condition or be the default flow.");
            }
        }
    }

    private static void validateAcyclicAndConnected(
            String startId,
            Map<String, JsonNode> elements,
            Map<String, JsonNode> flows,
            List<String> errors) {
        Map<String, List<String>> adjacency = new HashMap<>();
        Map<String, List<String>> reverse = new HashMap<>();
        Map<String, Integer> indegree = new HashMap<>();
        elements.keySet().forEach(id -> {
            adjacency.put(id, new ArrayList<>());
            reverse.put(id, new ArrayList<>());
            indegree.put(id, 0);
        });
        for (JsonNode flow : flows.values()) {
            String source = flow.path("sourceRef").asText();
            String target = flow.path("targetRef").asText();
            if (!elements.containsKey(source) || !elements.containsKey(target)) continue;
            adjacency.get(source).add(target);
            reverse.get(target).add(source);
            indegree.compute(target, (ignored, value) -> value + 1);
        }

        ArrayDeque<String> ready = new ArrayDeque<>();
        indegree.forEach((id, degree) -> {
            if (degree == 0) ready.add(id);
        });
        int visited = 0;
        while (!ready.isEmpty()) {
            String id = ready.removeFirst();
            visited++;
            for (String next : adjacency.get(id)) {
                int degree = indegree.compute(next, (ignored, value) -> value - 1);
                if (degree == 0) ready.addLast(next);
            }
        }
        if (visited != elements.size()) errors.add("Cycles are not supported in the initial process DSL.");

        Set<String> reachableFromStart = traverse(startId, adjacency);
        if (reachableFromStart.size() != elements.size()) {
            errors.add("Every process element must be reachable from the start event.");
        }
        Set<String> canReachEnd = new HashSet<>();
        for (Map.Entry<String, JsonNode> element : elements.entrySet()) {
            if (END.equals(element.getValue().path("type").asText())) {
                canReachEnd.addAll(traverse(element.getKey(), reverse));
            }
        }
        if (canReachEnd.size() != elements.size()) {
            errors.add("Every process element must be able to reach an end event.");
        }
    }

    private static Set<String> traverse(String start, Map<String, List<String>> adjacency) {
        Set<String> visited = new HashSet<>();
        ArrayDeque<String> queue = new ArrayDeque<>();
        queue.add(start);
        while (!queue.isEmpty()) {
            String current = queue.removeFirst();
            if (visited.add(current)) queue.addAll(adjacency.getOrDefault(current, List.of()));
        }
        return visited;
    }
}
