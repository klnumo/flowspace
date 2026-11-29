package kz.kaznu.diplom.processplatform.ai;

import com.fasterxml.jackson.databind.JsonNode;
import org.flowable.engine.ProcessEngine;
import org.flowable.engine.ProcessEngineConfiguration;
import org.flowable.engine.repository.Deployment;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Checks of a generated draft that go beyond the validator of the application. */
final class DraftChecks implements AutoCloseable {

    private static final Pattern CONDITION = Pattern.compile(
            "^\\$\\{([A-Za-z][A-Za-z0-9_]*)\\s*(?:==|!=|>=|<=|>|<)\\s*(.+)}$");

    private final ProcessEngine engine;

    DraftChecks() {
        engine = ProcessEngineConfiguration.createStandaloneInMemProcessEngineConfiguration()
                .setJdbcUrl("jdbc:h2:mem:ai-draft-checks;DB_CLOSE_DELAY=1000")
                .setDatabaseSchemaUpdate(ProcessEngineConfiguration.DB_SCHEMA_UPDATE_TRUE)
                .buildProcessEngine();
    }

    /** Deploys the XML into a real Flowable engine, which runs the BPMN XSD and its process validator. */
    String deploymentError(String bpmnXml) {
        try {
            Deployment deployment = engine.getRepositoryService().createDeployment()
                    .addString("draft.bpmn20.xml", bpmnXml)
                    .deploy();
            long definitions = engine.getRepositoryService().createProcessDefinitionQuery()
                    .deploymentId(deployment.getId()).count();
            engine.getRepositoryService().deleteDeployment(deployment.getId(), true);
            return definitions == 1 ? null : "Deployment created " + definitions + " process definitions.";
        } catch (RuntimeException exception) {
            return exception.getMessage();
        }
    }

    /**
     * Conditions that would fail or never match at run time: the variable is not a field filled by a task
     * before the gateway, or the compared literal does not fit the field type.
     */
    static List<String> conditionProblems(JsonNode dsl) {
        List<String> problems = new ArrayList<>();
        for (JsonNode flow : dsl.path("flows")) {
            String condition = flow.path("conditionExpression").asText();
            if (condition.isBlank()) continue;
            Matcher matcher = CONDITION.matcher(condition);
            if (!matcher.matches()) {
                problems.add("Unreadable condition " + condition);
                continue;
            }
            String variable = matcher.group(1);
            JsonNode field = null;
            for (JsonNode candidate : dsl.path("fields")) {
                if (variable.equals(candidate.path("id").asText())) field = candidate;
            }
            if (field == null) {
                problems.add("Variable " + variable + " is not a declared field.");
                continue;
            }
            String literal = matcher.group(2).trim();
            boolean fits = switch (field.path("type").asText()) {
                case "boolean" -> literal.equals("true") || literal.equals("false");
                case "number", "integer" -> literal.matches("-?\\d+(\\.\\d+)?");
                default -> literal.startsWith("'") || literal.startsWith("\"");
            };
            if (!fits) problems.add("Literal " + literal + " does not fit the type of field " + variable + ".");
            if (!filledBefore(dsl, flow.path("sourceRef").asText(), variable)) {
                problems.add("Field " + variable + " is not filled by a task before the gateway.");
            }
        }
        return problems;
    }

    private static boolean filledBefore(JsonNode dsl, String elementId, String variable) {
        ArrayDeque<String> queue = new ArrayDeque<>(List.of(elementId));
        Set<String> visited = new HashSet<>();
        while (!queue.isEmpty()) {
            String current = queue.removeFirst();
            if (!visited.add(current)) continue;
            for (JsonNode element : dsl.path("elements")) {
                if (!current.equals(element.path("id").asText())) continue;
                for (JsonNode ref : element.path("formFieldRefs")) {
                    if (variable.equals(ref.asText())) return true;
                }
            }
            for (JsonNode flow : dsl.path("flows")) {
                if (current.equals(flow.path("targetRef").asText())) queue.add(flow.path("sourceRef").asText());
            }
        }
        return false;
    }

    static int count(JsonNode dsl, String elementType) {
        int count = 0;
        for (JsonNode element : dsl.path("elements")) {
            if (elementType.equals(element.path("type").asText())) count++;
        }
        return count;
    }

    @Override
    public void close() {
        engine.close();
    }
}
