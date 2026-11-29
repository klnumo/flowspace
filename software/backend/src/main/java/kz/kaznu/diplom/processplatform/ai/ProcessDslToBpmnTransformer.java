package kz.kaznu.diplom.processplatform.ai;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
public class ProcessDslToBpmnTransformer {

    public String transform(JsonNode dsl) {
        JsonNode process = dsl.path("process");
        Map<String, JsonNode> elements = new HashMap<>();
        for (JsonNode element : dsl.path("elements")) {
            elements.put(element.path("id").asText(), element);
        }
        Map<String, JsonNode> fields = new HashMap<>();
        for (JsonNode field : dsl.path("fields")) {
            fields.put(field.path("id").asText(), field);
        }

        Map<String, JsonNode> roles = new HashMap<>();
        for (JsonNode role : dsl.path("roles")) {
            roles.put(role.path("id").asText(), role);
        }

        Map<String, Integer> layers = calculateLayers(elements, dsl.path("flows"));
        Map<Integer, List<String>> rows = new HashMap<>();
        for (String id : elements.keySet()) {
            rows.computeIfAbsent(layers.getOrDefault(id, 0), ignored -> new ArrayList<>()).add(id);
        }
        Map<String, int[]> positions = new HashMap<>();
        rows.forEach((layer, ids) -> {
            ids.sort(String::compareTo);
            for (int row = 0; row < ids.size(); row++) {
                positions.put(ids.get(row), new int[]{150 + layer * 190, 130 + row * 145});
            }
        });

        String processId = escape(process.path("key").asText());
        String processName = escape(process.path("name").asText());
        StringBuilder xml = new StringBuilder(4096);
        xml.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
                .append("<bpmn:definitions xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\" ")
                .append("xmlns:bpmn=\"http://www.omg.org/spec/BPMN/20100524/MODEL\" ")
                .append("xmlns:flowable=\"http://flowable.org/bpmn\" ")
                .append("xmlns:bpmndi=\"http://www.omg.org/spec/BPMN/20100524/DI\" ")
                .append("xmlns:dc=\"http://www.omg.org/spec/DD/20100524/DC\" ")
                .append("xmlns:di=\"http://www.omg.org/spec/DD/20100524/DI\" ")
                .append("id=\"Definitions_").append(processId)
                .append("\" targetNamespace=\"urn:kaznu:process-dsl:1.0\">\n")
                .append("  <bpmn:process id=\"").append(processId).append("\" name=\"")
                .append(processName).append("\" isExecutable=\"true\">\n");
        appendProcessDocumentation(xml, process, dsl.path("fields"));

        for (JsonNode element : dsl.path("elements")) appendElement(xml, element, roles, fields);
        for (JsonNode flow : dsl.path("flows")) appendFlow(xml, flow);
        xml.append("  </bpmn:process>\n")
                .append("  <bpmndi:BPMNDiagram id=\"BPMNDiagram_").append(processId).append("\">\n")
                .append("    <bpmndi:BPMNPlane id=\"BPMNPlane_").append(processId)
                .append("\" bpmnElement=\"").append(processId).append("\">\n");

        // Centre shapes of different sizes on the column and row axes of the 100x80 task cell.
        positions.replaceAll((id, point) -> new int[]{
                point[0] + (100 - elementWidth(elements.get(id))) / 2,
                point[1] + (80 - elementHeight(elements.get(id))) / 2});
        for (JsonNode element : dsl.path("elements")) appendShape(xml, element, positions);
        for (JsonNode flow : dsl.path("flows")) appendEdge(xml, flow, elements, positions);
        xml.append("    </bpmndi:BPMNPlane>\n")
                .append("  </bpmndi:BPMNDiagram>\n")
                .append("</bpmn:definitions>");
        return xml.toString();
    }

    private static void appendProcessDocumentation(StringBuilder xml, JsonNode process, JsonNode fields) {
        String description = process.path("description").asText();
        if (description.isBlank() && fields.isEmpty()) return;
        xml.append("    <bpmn:documentation>");
        if (!description.isBlank()) xml.append(escape(description)).append('\n');
        if (!fields.isEmpty()) {
            xml.append(FormMetadataParser.DOCUMENTATION_MARKER).append(escape(fields.toString()));
        }
        xml.append("</bpmn:documentation>\n");
    }

    public List<String> warnings(JsonNode dsl) {
        List<String> warnings = new ArrayList<>();
        Map<String, JsonNode> roles = new HashMap<>();
        for (JsonNode role : dsl.path("roles")) roles.put(role.path("id").asText(), role);
        for (JsonNode element : dsl.path("elements")) {
            if ("userTask".equals(element.path("type").asText())) {
                JsonNode role = roles.get(element.path("roleRef").asText());
                String group = role.path("candidateGroup").asText();
                warnings.add(group.isBlank()
                        ? "Для задачи «" + element.path("name").asText() + "» роль «" + role.path("name").asText()
                                + "» не привязана к группе: задача назначается инициатору процесса."
                        : "Задача «" + element.path("name").asText() + "» доступна группе «" + group
                                + "»: убедитесь, что такая группа или роль есть в Keycloak.");
            }
        }
        warnings.add("Проверьте роли, поля и условия шлюзов в редакторе. Черновик не опубликован автоматически.");
        return warnings;
    }

    private static void appendElement(
            StringBuilder xml,
            JsonNode element,
            Map<String, JsonNode> roles,
            Map<String, JsonNode> fields) {
        String id = escape(element.path("id").asText());
        String name = escape(element.path("name").asText());
        String type = element.path("type").asText();
        switch (type) {
            case "startEvent" -> xml.append("    <bpmn:startEvent id=\"").append(id)
                    .append("\" flowable:initiator=\"initiator\" name=\"").append(name).append("\" />\n");
            case "endEvent" -> xml.append("    <bpmn:endEvent id=\"").append(id)
                    .append("\" name=\"").append(name).append("\" />\n");
            case "exclusiveGateway" -> {
                xml.append("    <bpmn:exclusiveGateway id=\"").append(id)
                        .append("\" name=\"").append(name).append("\"");
                String defaultFlow = element.path("defaultFlowRef").asText();
                if (!defaultFlow.isBlank()) xml.append(" default=\"").append(escape(defaultFlow)).append("\"");
                xml.append(" />\n");
            }
            case "userTask" -> {
                String roleId = element.path("roleRef").asText();
                String group = roles.get(roleId).path("candidateGroup").asText();
                String dueIn = element.path("dueIn").asText();
                // A role with candidateGroup: any group member may claim the task. Otherwise the task goes to the
                // process starter so it is visible in their Inbox.
                xml.append("    <bpmn:userTask id=\"").append(id).append("\" name=\"").append(name).append("\"")
                        .append(group.isBlank()
                                ? " flowable:assignee=\"${initiator}\""
                                : " flowable:candidateGroups=\"" + escape(group) + "\"")
                        .append(dueIn.isBlank() ? "" : " flowable:dueDate=\"" + escape(dueIn) + "\"")
                        .append(">\n")
                        .append("      <bpmn:documentation>Role: ")
                        .append(escape(roles.get(roleId).path("name").asText()))
                        .append(" (").append(escape(roleId)).append(")");
                List<JsonNode> taskFields = new ArrayList<>();
                for (JsonNode fieldRef : element.path("formFieldRefs")) {
                    JsonNode field = fields.get(fieldRef.asText());
                    taskFields.add(field);
                    xml.append("\nField: ").append(escape(field.path("label").asText()))
                            .append(" [").append(escape(field.path("type").asText()))
                            .append(field.path("required").asBoolean(false) ? ", required" : "")
                            .append("]");
                }
                if (!taskFields.isEmpty()) {
                    xml.append('\n').append(FormMetadataParser.DOCUMENTATION_MARKER)
                            .append(escape(taskFields.toString()));
                }
                xml.append("</bpmn:documentation>\n")
                        .append("    </bpmn:userTask>\n");
            }
            default -> throw new IllegalArgumentException("Unsupported validated process element type: " + type);
        }
    }

    private static void appendFlow(StringBuilder xml, JsonNode flow) {
        String id = escape(flow.path("id").asText());
        xml.append("    <bpmn:sequenceFlow id=\"").append(id)
                .append("\" sourceRef=\"").append(escape(flow.path("sourceRef").asText()))
                .append("\" targetRef=\"").append(escape(flow.path("targetRef").asText())).append("\">");
        String condition = flow.path("conditionExpression").asText();
        if (!condition.isBlank()) {
            xml.append("\n      <bpmn:conditionExpression xsi:type=\"bpmn:tFormalExpression\">")
                    .append(escape(condition)).append("</bpmn:conditionExpression>\n    ");
        }
        xml.append("</bpmn:sequenceFlow>\n");
    }

    private static void appendShape(StringBuilder xml, JsonNode element, Map<String, int[]> positions) {
        String id = element.path("id").asText();
        int[] point = positions.get(id);
        int width = elementWidth(element);
        int height = elementHeight(element);
        xml.append("      <bpmndi:BPMNShape id=\"").append(escape(id)).append("_di\" bpmnElement=\"")
                .append(escape(id)).append("\">\n")
                .append("        <dc:Bounds x=\"").append(point[0]).append("\" y=\"").append(point[1])
                .append("\" width=\"").append(width).append("\" height=\"").append(height).append("\" />\n")
                .append("      </bpmndi:BPMNShape>\n");
    }

    private static void appendEdge(
            StringBuilder xml,
            JsonNode flow,
            Map<String, JsonNode> elements,
            Map<String, int[]> positions) {
        String sourceId = flow.path("sourceRef").asText();
        String targetId = flow.path("targetRef").asText();
        int[] source = positions.get(sourceId);
        int[] target = positions.get(targetId);
        int sourceWidth = elementWidth(elements.get(sourceId));
        int targetHeight = elementHeight(elements.get(targetId));
        int targetWidth = elementWidth(elements.get(targetId));
        int startX = source[0] + sourceWidth;
        int startY = source[1] + elementHeight(elements.get(sourceId)) / 2;
        int endX = target[0];
        int endY = target[1] + targetHeight / 2;
        xml.append("      <bpmndi:BPMNEdge id=\"").append(escape(flow.path("id").asText()))
                .append("_di\" bpmnElement=\"").append(escape(flow.path("id").asText())).append("\">\n")
                .append("        <di:waypoint x=\"").append(startX).append("\" y=\"").append(startY).append("\" />\n");
        if (startY != endY) {
            int middleX = Math.max(startX + 30, (startX + endX) / 2);
            xml.append("        <di:waypoint x=\"").append(middleX).append("\" y=\"").append(startY).append("\" />\n")
                    .append("        <di:waypoint x=\"").append(middleX).append("\" y=\"").append(endY).append("\" />\n");
        }
        xml.append("        <di:waypoint x=\"").append(endX).append("\" y=\"").append(endY).append("\" />\n")
                .append("      </bpmndi:BPMNEdge>\n");
    }

    private static int elementWidth(JsonNode element) {
        String type = element.path("type").asText();
        if ("startEvent".equals(type) || "endEvent".equals(type)) return 36;
        return "exclusiveGateway".equals(type) ? 50 : 100;
    }

    private static int elementHeight(JsonNode element) {
        String type = element.path("type").asText();
        if ("startEvent".equals(type) || "endEvent".equals(type)) return 36;
        return "exclusiveGateway".equals(type) ? 50 : 80;
    }

    private static Map<String, Integer> calculateLayers(Map<String, JsonNode> elements, JsonNode flows) {
        Map<String, Integer> indegree = new HashMap<>();
        Map<String, List<String>> outgoing = new HashMap<>();
        Map<String, Integer> layers = new HashMap<>();
        for (String id : elements.keySet()) {
            indegree.put(id, 0);
            outgoing.put(id, new ArrayList<>());
            layers.put(id, 0);
        }
        for (JsonNode flow : flows) {
            String source = flow.path("sourceRef").asText();
            String target = flow.path("targetRef").asText();
            outgoing.get(source).add(target);
            indegree.compute(target, (ignored, value) -> value + 1);
        }
        ArrayDeque<String> ready = new ArrayDeque<>();
        indegree.forEach((id, degree) -> {
            if (degree == 0) ready.add(id);
        });
        while (!ready.isEmpty()) {
            String current = ready.removeFirst();
            for (String next : outgoing.get(current)) {
                layers.compute(next, (ignored, value) -> Math.max(value, layers.get(current) + 1));
                int degree = indegree.compute(next, (ignored, value) -> value - 1);
                if (degree == 0) ready.addLast(next);
            }
        }
        return layers;
    }

    private static String escape(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&apos;");
    }
}
