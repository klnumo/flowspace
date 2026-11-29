package kz.kaznu.diplom.processplatform.ai;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;
import org.xml.sax.helpers.DefaultHandler;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reverse of {@link ProcessDslToBpmnTransformer} for the supported subset (start, user task, exclusive gateway, end).
 * Works on a strict whitelist: anything the DSL cannot express is either rejected or reported as a warning,
 * so that an AI refinement never drops parts of a diagram silently.
 */
@Component
public class BpmnToDslConverter {

    private static final String BPMN_NS = "http://www.omg.org/spec/BPMN/20100524/MODEL";
    private static final String DI_NS = "http://www.omg.org/spec/BPMN/20100524/DI";
    private static final String FLOWABLE_NS = "http://flowable.org/bpmn";
    private static final String INITIATOR_ASSIGNEE = "${initiator}";
    private static final Pattern IDENTIFIER = Pattern.compile("^[A-Za-z][A-Za-z0-9_-]{0,63}$");
    private static final Pattern DUE_IN =
            Pattern.compile("^P(?=\\d|T\\d)(\\d{1,3}D)?(T(?=\\d)(\\d{1,4}H)?(\\d{1,4}M)?)?$");
    private static final Pattern ROLE_LINE =
            Pattern.compile("^Role: ([^\\n]+) \\(([A-Za-z][A-Za-z0-9_-]{0,63})\\)[ \\t]*(?=\\n|$)");
    private static final Pattern FIELD_LINE = Pattern.compile("^Field: .* \\[[^\\]]*]$");
    private static final Set<String> SUPPORTED_NODES =
            Set.of("startEvent", "userTask", "exclusiveGateway", "endEvent");
    private static final Set<String> DECORATIONS = Set.of("textAnnotation", "association", "group", "laneSet");

    public record Conversion(ObjectNode dsl, List<String> warnings) {
    }

    private record RoleKey(String declaredId, String name, String group) {
    }

    private record ParsedTask(ObjectNode node, String declaredRoleId, String roleName, String group) {
    }

    private record Documentation(String text, JsonNode fields) {
    }

    private final ObjectMapper objectMapper;
    private final ProcessDslValidator validator;

    public BpmnToDslConverter(ObjectMapper objectMapper, ProcessDslValidator validator) {
        this.objectMapper = objectMapper;
        this.validator = validator;
    }

    public Conversion convert(String bpmnXml) {
        Element definitions = parse(bpmnXml).getDocumentElement();
        if (!isBpmn(definitions, "definitions")) {
            throw failure("Это не BPMN 2.0 XML: ожидается корневой элемент definitions.");
        }
        List<String> warnings = new ArrayList<>();
        Element process = findProcess(definitions, warnings);

        requireAttributes(process, "Процесс", Set.of("id", "name", "isExecutable"), Set.of());
        String key = attribute(process, "id");
        String name = attribute(process, "name");
        if (name.isBlank()) {
            name = key;
            warnings.add("У процесса нет названия: использован ключ «" + key + "».");
        }
        if ("false".equals(attribute(process, "isExecutable"))) {
            warnings.add("Процесс был помечен как неисполняемый; в новой схеме он будет исполняемым.");
        }

        List<Element> nodes = new ArrayList<>();
        List<Element> flows = new ArrayList<>();
        List<Element> processDocs = new ArrayList<>();
        List<String> unsupported = new ArrayList<>();
        for (Element child : children(process)) {
            String tag = child.getLocalName();
            if (!BPMN_NS.equals(child.getNamespaceURI())) {
                unsupported.add(describe(child));
            } else if (SUPPORTED_NODES.contains(tag)) {
                nodes.add(child);
            } else if ("sequenceFlow".equals(tag)) {
                flows.add(child);
            } else if ("documentation".equals(tag)) {
                processDocs.add(child);
            } else if ("extensionElements".equals(tag)) {
                requireEmpty(child, "Процесс");
            } else if (DECORATIONS.contains(tag)) {
                addOnce(warnings, "Комментарии, группы и дорожки не поддерживаются AI-доработкой и будут удалены.");
            } else {
                unsupported.add(describe(child));
            }
        }
        if (!unsupported.isEmpty()) {
            throw failure("AI-доработка поддерживает только начало, пользовательские задачи, "
                    + "исключающие шлюзы и завершение. Не переносятся: "
                    + String.join(", ", unsupported.stream().limit(10).toList()) + ".");
        }

        Documentation processDocumentation = readDocumentation(processDocs, "Процесс");
        Map<String, JsonNode> fields = new LinkedHashMap<>();
        mergeFields(fields, processDocumentation.fields(), "Процесс");
        Set<String> processFieldIds = new HashSet<>(fields.keySet());

        ArrayNode elements = objectMapper.createArrayNode();
        List<ParsedTask> tasks = new ArrayList<>();
        for (Element node : nodes) {
            String type = node.getLocalName();
            ObjectNode element = elements.addObject();
            String id = attribute(node, "id");
            element.put("id", id);
            element.put("type", type);
            element.put("name", elementName(node, type, id, warnings));
            String label = "«" + element.path("name").asText() + "»";
            switch (type) {
                case "startEvent" -> {
                    checkNode(node, label, Set.of("id", "name"), Set.of("initiator"), warnings);
                    String initiator = flowable(node, "initiator");
                    if (!initiator.isBlank() && !"initiator".equals(initiator)) {
                        throw failure("Начало " + label + ": переменная инициатора «" + initiator
                                + "» не переносится, поддерживается только «initiator».");
                    }
                }
                case "endEvent" -> checkNode(node, label, Set.of("id", "name"), Set.of(), warnings);
                case "exclusiveGateway" -> {
                    checkNode(node, label, Set.of("id", "name", "default", "gatewayDirection"), Set.of(), warnings);
                    String defaultFlow = attribute(node, "default");
                    if (!defaultFlow.isBlank()) element.put("defaultFlowRef", defaultFlow);
                }
                default -> tasks.add(readTask(node, element, label, fields, processFieldIds, warnings));
            }
        }

        ArrayNode flowArray = objectMapper.createArrayNode();
        for (Element sequenceFlow : flows) flowArray.add(readFlow(sequenceFlow, warnings));

        ObjectNode dsl = objectMapper.createObjectNode();
        dsl.put("schemaVersion", "1.0");
        ObjectNode processNode = dsl.putObject("process");
        processNode.put("key", key);
        processNode.put("name", name);
        if (!processDocumentation.text().isBlank()) processNode.put("description", processDocumentation.text());
        processNode.put("version", 1);
        ArrayNode roles = assignRoles(tasks, usedIds(fields, elements, flowArray), warnings);
        dsl.set("roles", roles);
        ArrayNode fieldArray = dsl.putArray("fields");
        fields.values().forEach(fieldArray::add);
        dsl.set("elements", elements);
        dsl.set("flows", flowArray);

        try {
            validator.validate(dsl.toString());
        } catch (InvalidProcessDraftException exception) {
            throw new InvalidProcessDraftException(
                    "Текущую схему нельзя передать на AI-доработку, исправьте её в редакторе: "
                            + exception.getMessage(), exception);
        }
        return new Conversion(dsl, List.copyOf(warnings));
    }

    private static org.w3c.dom.Document parse(String xml) {
        try {
            // JDK parser with DTDs and every kind of external access disabled (XXE, entity expansion).
            DocumentBuilderFactory factory = DocumentBuilderFactory.newDefaultInstance();
            factory.setNamespaceAware(true);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            DocumentBuilder builder = factory.newDocumentBuilder();
            builder.setErrorHandler(new DefaultHandler());
            return builder.parse(new InputSource(new StringReader(xml)));
        } catch (SAXException | IOException exception) {
            throw new InvalidProcessDraftException(
                    "Не удалось разобрать BPMN XML (повреждённый документ или запрещённый DOCTYPE).", exception);
        } catch (ParserConfigurationException exception) {
            throw new IllegalStateException("Could not configure the secure XML parser.", exception);
        }
    }

    private static Element findProcess(Element definitions, List<String> warnings) {
        List<Element> processes = new ArrayList<>();
        for (Element child : children(definitions)) {
            if (isBpmn(child, "process")) {
                processes.add(child);
            } else if (DI_NS.equals(child.getNamespaceURI())) {
                addOnce(warnings, "Расположение элементов будет построено заново: ручная раскладка и оформление "
                        + "не сохраняются.");
            } else if (isBpmn(child, "category") || isBpmn(child, "documentation")) {
                addOnce(warnings, "Общие примечания и категории диаграммы не переносятся.");
            } else {
                throw failure("AI-доработка не переносит элемент диаграммы " + describe(child)
                        + " (пулы, сообщения, сигналы и ошибки не поддерживаются).");
            }
        }
        if (processes.size() != 1) throw failure("В диаграмме должен быть ровно один процесс.");
        return processes.get(0);
    }

    private ParsedTask readTask(
            Element node,
            ObjectNode element,
            String label,
            Map<String, JsonNode> fields,
            Set<String> processFieldIds,
            List<String> warnings) {
        String subject = "Задача " + label;
        List<Element> docs = checkNode(node, label, Set.of("id", "name"),
                Set.of("assignee", "candidateGroups", "candidateUsers", "dueDate"), null);
        Documentation documentation = readDocumentation(docs, subject);

        String assignee = flowable(node, "assignee");
        String group = flowable(node, "candidateGroups");
        if (!flowable(node, "candidateUsers").isBlank()) {
            throw failure(subject + ": назначение пользователям (candidateUsers) не переносится.");
        }
        if (!group.isBlank()) {
            if (!IDENTIFIER.matcher(group).matches()) {
                throw failure(subject + ": поддерживается только одна группа-кандидат с латинским именем, "
                        + "а указано «" + group + "».");
            }
            if (!assignee.isBlank()) {
                throw failure(subject + ": одновременно заданы исполнитель и группа-кандидат; оставьте что-то одно.");
            }
        } else if (assignee.isBlank()) {
            warnings.add(subject + " не имела исполнителя: она будет назначена инициатору процесса.");
        } else if (!INITIATOR_ASSIGNEE.equals(assignee)) {
            throw failure(subject + ": исполнитель «" + assignee + "» не переносится, поддерживаются только "
                    + "инициатор (${initiator}) или группа-кандидат.");
        }

        String dueDate = flowable(node, "dueDate");
        if (!dueDate.isBlank()) {
            if (!DUE_IN.matcher(dueDate).matches()) {
                throw failure(subject + ": срок «" + dueDate + "» не переносится, поддерживается только "
                        + "длительность ISO 8601 (например PT8H или P2D), но не дата.");
            }
            element.put("dueIn", dueDate);
        }

        String notes = documentation.text();
        String roleId = null;
        String roleName = null;
        Matcher role = ROLE_LINE.matcher(notes);
        if (role.find()) {
            roleName = role.group(1);
            roleId = role.group(2);
            notes = notes.substring(role.end()).strip();
        } else {
            warnings.add(subject + " не имела роли: роль будет создана автоматически.");
        }
        if (documentation.fields() != null) {
            // "Field:" lines are a human-readable copy of the form metadata written by the transformer.
            notes = String.join("\n", notes.lines()
                    .filter(line -> !FIELD_LINE.matcher(line).matches())
                    .toList()).strip();
        }
        if (!notes.isBlank()) warnings.add(subject + ": текстовые примечания (documentation) не переносятся.");

        if (documentation.fields() != null && !documentation.fields().isEmpty()) {
            mergeFields(fields, documentation.fields(), subject);
            ArrayNode refs = element.putArray("formFieldRefs");
            for (JsonNode field : documentation.fields()) {
                String fieldId = field.path("id").asText();
                refs.add(fieldId);
                if (!processFieldIds.contains(fieldId)) {
                    warnings.add("Поле «" + field.path("label").asText() + "» было только в форме задачи " + label
                            + ": после доработки оно появится и в стартовой форме.");
                }
            }
        }
        return new ParsedTask(element, roleId, roleName, group);
    }

    private ObjectNode readFlow(Element flow, List<String> warnings) {
        String id = attribute(flow, "id");
        String subject = "Переход " + id;
        requireAttributes(flow, subject, Set.of("id", "name", "sourceRef", "targetRef", "isImmediate"), Set.of());
        ObjectNode result = objectMapper.createObjectNode();
        result.put("id", id);
        result.put("sourceRef", attribute(flow, "sourceRef"));
        result.put("targetRef", attribute(flow, "targetRef"));
        if (!attribute(flow, "name").isBlank()) {
            warnings.add("Подпись перехода «" + attribute(flow, "name") + "» не переносится.");
        }
        for (Element child : children(flow)) {
            if (isBpmn(child, "conditionExpression") && !result.has("conditionExpression")) {
                if (!attribute(child, "language").isBlank() || !children(child).isEmpty()) {
                    throw failure(subject + ": условие на другом языке выражений не переносится.");
                }
                String condition = child.getTextContent().strip();
                if (!condition.isBlank()) result.put("conditionExpression", condition);
            } else if (isBpmn(child, "documentation")) {
                warnings.add(subject + ": примечания не переносятся.");
            } else if (isBpmn(child, "extensionElements")) {
                requireEmpty(child, subject);
            } else {
                throw failure(subject + ": не переносится " + describe(child) + ".");
            }
        }
        return result;
    }

    /** Validates attributes and children of a flow node; returns its documentation elements. */
    private static List<Element> checkNode(
            Element node,
            String label,
            Set<String> plainAttributes,
            Set<String> flowableAttributes,
            List<String> warnings) {
        String subject = describeType(node.getLocalName()) + " " + label;
        requireAttributes(node, subject, plainAttributes, flowableAttributes);
        List<Element> documentation = new ArrayList<>();
        for (Element child : children(node)) {
            if (isBpmn(child, "documentation")) {
                documentation.add(child);
            } else if (isBpmn(child, "extensionElements")) {
                requireEmpty(child, subject);
            } else if (!isBpmn(child, "incoming") && !isBpmn(child, "outgoing")) {
                throw failure(subject + ": не переносится " + describe(child)
                        + " (таймеры, события и циклы не поддерживаются).");
            }
        }
        // User tasks pass null: their documentation is parsed by the caller.
        if (warnings != null && !documentation.isEmpty()) {
            warnings.add(subject + ": примечания не переносятся.");
        }
        return documentation;
    }

    private static void requireAttributes(
            Element element, String subject, Set<String> plain, Set<String> flowable) {
        NamedNodeMap attributes = element.getAttributes();
        for (int index = 0; index < attributes.getLength(); index++) {
            Node attribute = attributes.item(index);
            String namespace = attribute.getNamespaceURI();
            if (XMLConstants.XMLNS_ATTRIBUTE_NS_URI.equals(namespace) || attribute.getNodeValue().isBlank()) continue;
            boolean supported = namespace == null && plain.contains(attribute.getLocalName())
                    || FLOWABLE_NS.equals(namespace) && flowable.contains(attribute.getLocalName());
            if (!supported) {
                throw failure(subject + ": настройка «" + attribute.getNodeName()
                        + "» не поддерживается AI-доработкой и была бы потеряна.");
            }
        }
    }

    private static void requireEmpty(Element extensionElements, String subject) {
        if (!children(extensionElements).isEmpty()) {
            throw failure(subject + ": расширения (listeners, свойства форм и т. п.) не переносятся.");
        }
    }

    private Documentation readDocumentation(List<Element> docs, String subject) {
        StringBuilder text = new StringBuilder();
        JsonNode fields = null;
        for (Element doc : docs) {
            if (!children(doc).isEmpty()) throw failure(subject + ": documentation должна содержать только текст.");
            String content = doc.getTextContent().replace("\r\n", "\n");
            int marker = content.indexOf(FormMetadataParser.DOCUMENTATION_MARKER);
            if (marker >= 0) {
                if (fields != null) throw failure(subject + ": метаданные формы заданы несколько раз.");
                fields = readFields(content.substring(marker + FormMetadataParser.DOCUMENTATION_MARKER.length()),
                        subject);
                content = content.substring(0, marker);
            }
            if (!content.isBlank()) {
                if (!text.isEmpty()) text.append('\n');
                text.append(content.strip());
            }
        }
        return new Documentation(text.toString(), fields);
    }

    private JsonNode readFields(String json, String subject) {
        try {
            JsonNode fields = objectMapper.readerFor(JsonNode.class)
                    .with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .readValue(json.strip());
            if (fields != null && fields.isArray()) return fields;
        } catch (IOException exception) {
            throw new InvalidProcessDraftException(subject + ": повреждены метаданные формы.", exception);
        }
        throw failure(subject + ": метаданные формы должны быть JSON-массивом.");
    }

    private static void mergeFields(Map<String, JsonNode> fields, JsonNode additions, String subject) {
        if (additions == null) return;
        for (JsonNode field : additions) {
            String id = field.path("id").asText();
            if (!field.isObject() || id.isBlank()) throw failure(subject + ": поле формы без идентификатора.");
            JsonNode existing = fields.putIfAbsent(id, field);
            if (existing != null && !existing.equals(field)) {
                throw failure(subject + ": поле «" + id + "» описано по-разному в разных формах.");
            }
        }
    }

    private static Set<String> usedIds(Map<String, JsonNode> fields, ArrayNode elements, ArrayNode flows) {
        Set<String> ids = new HashSet<>(fields.keySet());
        elements.forEach(element -> ids.add(element.path("id").asText()));
        flows.forEach(flow -> ids.add(flow.path("id").asText()));
        return ids;
    }

    /**
     * Tasks with the same declared role and group share a role. If the assignment of one of them was changed
     * in the editor, the role is split so that every task keeps its own assignment.
     */
    private ArrayNode assignRoles(List<ParsedTask> tasks, Set<String> usedIds, List<String> warnings) {
        ArrayNode roles = objectMapper.createArrayNode();
        Map<RoleKey, String> assigned = new LinkedHashMap<>();
        Set<String> declaredIds = new HashSet<>();
        for (ParsedTask task : tasks) {
            boolean declared = task.declaredRoleId() != null;
            String baseId = declared ? task.declaredRoleId()
                    : task.group().isBlank() ? "initiatorRole" : "groupRole";
            String name = declared ? task.roleName()
                    : task.group().isBlank() ? "Инициатор" : "Группа " + task.group();
            RoleKey key = new RoleKey(baseId, name, task.group());
            String roleId = assigned.get(key);
            if (roleId == null) {
                roleId = unique(baseId, usedIds);
                assigned.put(key, roleId);
                ObjectNode role = roles.addObject();
                role.put("id", roleId);
                role.put("name", name);
                if (!task.group().isBlank()) role.put("candidateGroup", task.group());
                if (declared && !declaredIds.add(baseId)) {
                    warnings.add("Задачи с ролью «" + name + "» назначены по-разному: роль разделена на несколько.");
                }
            }
            task.node().put("roleRef", roleId);
        }
        return roles;
    }

    private static String unique(String base, Set<String> usedIds) {
        String candidate = base;
        for (int suffix = 2; !usedIds.add(candidate); suffix++) {
            String tail = "_" + suffix;
            candidate = base.substring(0, Math.min(base.length(), 64 - tail.length())) + tail;
        }
        return candidate;
    }

    private static String elementName(Element node, String type, String id, List<String> warnings) {
        String name = attribute(node, "name");
        if (!name.isBlank()) return name;
        String fallback = switch (type) {
            case "startEvent" -> "Начало";
            case "endEvent" -> "Завершение";
            case "exclusiveGateway" -> "Решение";
            default -> "Задача";
        };
        warnings.add("Элементу " + id + " без названия присвоено имя «" + fallback + "».");
        return fallback;
    }

    private static String describeType(String tag) {
        return switch (tag) {
            case "startEvent" -> "Начало";
            case "endEvent" -> "Завершение";
            case "exclusiveGateway" -> "Шлюз";
            case "userTask" -> "Задача";
            case "serviceTask" -> "сервисная задача";
            case "intermediateCatchEvent", "intermediateThrowEvent" -> "промежуточное событие (таймер/сообщение)";
            case "boundaryEvent" -> "граничное событие (таймер/ошибка)";
            case "parallelGateway" -> "параллельный шлюз";
            case "inclusiveGateway" -> "включающий шлюз";
            case "subProcess" -> "подпроцесс";
            case "timerEventDefinition" -> "таймер";
            default -> tag;
        };
    }

    private static String describe(Element element) {
        String name = element.getAttribute("name");
        String id = element.getAttribute("id");
        String label = !name.isBlank() ? name : id;
        return describeType(element.getLocalName()) + (label.isBlank() ? "" : " «" + label + "»");
    }

    private static List<Element> children(Element parent) {
        List<Element> result = new ArrayList<>();
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element element) result.add(element);
        }
        return result;
    }

    private static boolean isBpmn(Element element, String tag) {
        return BPMN_NS.equals(element.getNamespaceURI()) && tag.equals(element.getLocalName());
    }

    private static String attribute(Element element, String name) {
        return element.getAttribute(name).strip();
    }

    private static String flowable(Element element, String name) {
        return element.getAttributeNS(FLOWABLE_NS, name).strip();
    }

    private static void addOnce(List<String> warnings, String warning) {
        if (!warnings.contains(warning)) warnings.add(warning);
    }

    private static InvalidProcessDraftException failure(String message) {
        return new InvalidProcessDraftException(message);
    }
}
