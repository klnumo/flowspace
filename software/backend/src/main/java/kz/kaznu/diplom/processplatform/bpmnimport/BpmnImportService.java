package kz.kaznu.diplom.processplatform.bpmnimport;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.w3c.dom.Attr;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;
import org.xml.sax.SAXException;
import org.xml.sax.SAXParseException;
import org.xml.sax.InputSource;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.Transformer;
import javax.xml.transform.TransformerException;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Converts a BPMN 2.0 file exported by Camunda 7/8 or Bizagi into the Flowable dialect of the platform.
 *
 * <p>Rules (every change is reported to the user):
 * <ul>
 *   <li>{@code camunda:*} attributes with a Flowable equivalent are renamed to {@code flowable:*};</li>
 *   <li>{@code camunda:formData} fields are moved into the platform form metadata (documentation marker);</li>
 *   <li>listeners and their fields are renamed, other Camunda extensions (inputOutput, properties, connectors,
 *       external tasks) are removed;</li>
 *   <li>extensions of other vendors (Bizagi and others) are removed;</li>
 *   <li>BPMN elements and the BPMN diagram (DI/DC) are kept as they are.</li>
 * </ul>
 * The input is parsed without DOCTYPE and external entities, so an uploaded file cannot read server files.
 */
@Service
public class BpmnImportService {

    static final String BPMN_NS = "http://www.omg.org/spec/BPMN/20100524/MODEL";
    static final String BPMNDI_NS = "http://www.omg.org/spec/BPMN/20100524/DI";
    static final String DC_NS = "http://www.omg.org/spec/DD/20100524/DC";
    static final String DI_NS = "http://www.omg.org/spec/DD/20100524/DI";
    static final String FLOWABLE_NS = "http://flowable.org/bpmn";
    static final String CAMUNDA_NS = "http://camunda.org/schema/1.0/bpmn";
    static final String FORM_MARKER = "FLOWSPACE_FORM_SCHEMA_V1:";
    static final int MAX_BYTES = 2 * 1024 * 1024;

    private static final Pattern FIELD_ID = Pattern.compile("^[A-Za-z][A-Za-z0-9_-]{0,63}$");
    private static final ObjectMapper JSON = new ObjectMapper();

    /** Camunda attributes with a direct Flowable counterpart (camunda name -> flowable name). */
    private static final Map<String, String> CAMUNDA_ATTRIBUTES = Map.ofEntries(
            Map.entry("assignee", "assignee"),
            Map.entry("candidateGroups", "candidateGroups"),
            Map.entry("candidateUsers", "candidateUsers"),
            Map.entry("dueDate", "dueDate"),
            Map.entry("priority", "priority"),
            Map.entry("formKey", "formKey"),
            Map.entry("class", "class"),
            Map.entry("delegateExpression", "delegateExpression"),
            Map.entry("expression", "expression"),
            Map.entry("event", "event"),
            Map.entry("resultVariable", "resultVariableName"),
            Map.entry("calledElement", "calledElement"),
            Map.entry("exclusive", "exclusive"));

    /** Camunda elements renamed to the Flowable element with the same local name. */
    private static final Set<String> CAMUNDA_ELEMENTS_RENAMED = Set.of(
            "executionListener", "taskListener", "field", "string", "expression");

    /** Namespaces whose content is kept. Everything else is a vendor extension and is removed. */
    private static final Set<String> KEPT_NAMESPACES = Set.of(
            BPMN_NS, BPMNDI_NS, DC_NS, DI_NS, FLOWABLE_NS, CAMUNDA_NS,
            XMLConstants.W3C_XML_SCHEMA_INSTANCE_NS_URI, XMLConstants.XMLNS_ATTRIBUTE_NS_URI, XMLConstants.XML_NS_URI);

    public BpmnImportResponse normalize(String xml) {
        if (xml == null || xml.isBlank()) {
            throw new InvalidBpmnImportException("Файл пуст. Выберите файл BPMN 2.0 (.bpmn или .xml).");
        }
        if (xml.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            throw new InvalidBpmnImportException("Файл больше 2 МБ. Уменьшите диаграмму или разделите процесс.");
        }
        Document doc = parse(xml);
        Element definitions = doc.getDocumentElement();
        if (!BPMN_NS.equals(definitions.getNamespaceURI()) || !"definitions".equals(definitions.getLocalName())) {
            throw new InvalidBpmnImportException(
                    "Файл не похож на BPMN 2.0: корневой элемент должен быть definitions из пространства BPMN 2.0.");
        }
        if (definitions.getElementsByTagNameNS(BPMN_NS, "process").getLength() == 0) {
            throw new InvalidBpmnImportException("В файле нет процесса (bpmn:process). Экспортируйте диаграмму вместе с процессом.");
        }

        Notes notes = new Notes();
        removeVendorExtensions(definitions, notes);
        convertCamundaFormData(doc, definitions, notes);
        renameCamundaElements(doc, definitions, notes);
        renameCamundaAttributes(doc, definitions, notes);
        declareFlowableNamespace(definitions);
        if (definitions.getElementsByTagNameNS(BPMNDI_NS, "BPMNDiagram").getLength() == 0) {
            notes.add("В файле нет диаграммы (BPMNDiagram): элементы без координат, расположите их в редакторе.");
        }
        return new BpmnImportResponse(serialize(doc), notes.messages());
    }

    private static Document parse(String xml) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            return factory.newDocumentBuilder().parse(new InputSource(new StringReader(xml)));
        } catch (SAXParseException exception) {
            throw new InvalidBpmnImportException("Файл не является корректным XML (строка "
                    + exception.getLineNumber() + "): " + exception.getMessage());
        } catch (SAXException | IOException exception) {
            throw new InvalidBpmnImportException("Файл не является корректным XML или содержит запрещённые объявления (DOCTYPE).");
        } catch (ParserConfigurationException exception) {
            throw new IllegalStateException("XML parser is not configured", exception);
        }
    }

    /** Removes elements and attributes of vendor namespaces (Bizagi and others) that Flowable cannot read. */
    private static void removeVendorExtensions(Element root, Notes notes) {
        for (Element element : allElements(root)) {
            if (!isAttached(element, root)) continue;
            String ns = element.getNamespaceURI();
            if (ns != null && !KEPT_NAMESPACES.contains(ns)) {
                notes.add("Удалён элемент расширения «" + qualifiedName(element) + "» (не поддерживается платформой).");
                element.getParentNode().removeChild(element);
                continue;
            }
            NamedNodeMap attributes = element.getAttributes();
            List<Attr> foreign = new ArrayList<>();
            for (int i = 0; i < attributes.getLength(); i++) {
                Attr attr = (Attr) attributes.item(i);
                String attrNs = attr.getNamespaceURI();
                if (attrNs != null && !KEPT_NAMESPACES.contains(attrNs)) foreign.add(attr);
            }
            for (Attr attr : foreign) {
                notes.add("Удалён атрибут «" + attr.getName() + "» из чужого расширения (не поддерживается платформой).");
                element.removeAttributeNode(attr);
            }
        }
    }

    /** Moves camunda:formData/camunda:formField into the platform form metadata of the owning element. */
    private static void convertCamundaFormData(Document doc, Element root, Notes notes) {
        for (Element formData : elementsIn(root, CAMUNDA_NS, "formData")) {
            if (!isAttached(formData, root)) continue;
            Element owner = (Element) formData.getParentNode().getParentNode();
            if (owner == null) continue;
            if ("startEvent".equals(owner.getLocalName())) {
                // Start-form fields live in the process documentation in the platform's format.
                owner = (Element) owner.getParentNode();
            }
            List<Map<String, Object>> fields = new ArrayList<>();
            for (Element formField : childElements(formData, CAMUNDA_NS, "formField")) {
                Map<String, Object> field = convertFormField(formField, notes);
                if (field != null) fields.add(field);
            }
            formData.getParentNode().removeChild(formData);
            if (fields.isEmpty()) {
                notes.add("Пустой camunda:formData удалён.");
                continue;
            }
            String json = toJson(fields);
            Element documentation = childElements(owner, BPMN_NS, "documentation").stream().findFirst().orElse(null);
            if (documentation == null) {
                documentation = doc.createElementNS(BPMN_NS, "bpmn:documentation");
                owner.insertBefore(documentation, owner.getFirstChild());
                documentation.setTextContent(FORM_MARKER + json);
            } else if (documentation.getTextContent().contains(FORM_MARKER)) {
                notes.add("Поля формы уже заданы в описании: formData Camunda не перенесён, проверьте поля в редакторе.");
                continue;
            } else {
                documentation.setTextContent(documentation.getTextContent() + "\n" + FORM_MARKER + json);
            }
            notes.add("Поля формы camunda:formData перенесены в описание (" + fields.size() + " полей).");
        }
    }

    private static Map<String, Object> convertFormField(Element formField, Notes notes) {
        String id = formField.getAttribute("id");
        if (!FIELD_ID.matcher(id).matches()) {
            notes.add("Поле формы с недопустимым идентификатором «" + id + "» пропущено (нужны латиница, цифры, «_» и «-»).");
            return null;
        }
        String camundaType = formField.getAttribute("type");
        String type = switch (camundaType) {
            case "", "string" -> "string";
            case "long" -> "integer";
            case "boolean" -> "boolean";
            case "date" -> "date";
            case "enum" -> {
                notes.add("Поле «" + id + "»: тип enum преобразован в строку (список значений не перенесён).");
                yield "string";
            }
            default -> {
                notes.add("Поле «" + id + "»: тип «" + camundaType + "» преобразован в строку.");
                yield "string";
            }
        };
        Map<String, Object> field = new LinkedHashMap<>();
        field.put("id", id);
        String label = formField.getAttribute("label");
        field.put("label", label.isBlank() ? id : label);
        field.put("type", type);
        boolean required = false;
        for (Element constraint : elementsIn(formField, CAMUNDA_NS, "constraint")) {
            if ("required".equals(constraint.getAttribute("name"))) required = true;
        }
        field.put("required", required);
        return field;
    }

    /** Renames camunda listeners/fields/strings to Flowable and removes the remaining Camunda-only extensions. */
    private static void renameCamundaElements(Document doc, Element root, Notes notes) {
        for (Element element : allElements(root)) {
            if (!isAttached(element, root) || !CAMUNDA_NS.equals(element.getNamespaceURI())) continue;
            String local = element.getLocalName();
            if (CAMUNDA_ELEMENTS_RENAMED.contains(local)) {
                renameToFlowable(doc, element);
                notes.add("camunda:" + local + " → flowable:" + local + ".");
            } else {
                notes.add("Удалён элемент camunda:" + local + " (не поддерживается: inputOutput, properties, коннекторы, внешние задачи и т.п.).");
                element.getParentNode().removeChild(element);
            }
        }
    }

    /** Renames camunda:* attributes to flowable:*, drops the unsupported ones and handles async/external specially. */
    private static void renameCamundaAttributes(Document doc, Element root, Notes notes) {
        for (Element element : allElements(root)) {
            if (!isAttached(element, root)) continue;
            NamedNodeMap attributes = element.getAttributes();
            List<Attr> camunda = new ArrayList<>();
            for (int i = 0; i < attributes.getLength(); i++) {
                Attr attr = (Attr) attributes.item(i);
                if (CAMUNDA_NS.equals(attr.getNamespaceURI())) camunda.add(attr);
            }
            for (Attr attr : camunda) {
                String local = attr.getLocalName();
                String value = attr.getValue();
                element.removeAttributeNode(attr);
                if ("type".equals(local) && "external".equals(value)) {
                    notes.add("Внешние задачи Camunda (type=external) не поддерживаются: тип удалён, задача сохранена как есть.");
                } else if ("topic".equals(local)) {
                    notes.add("Атрибут camunda:topic удалён (внешние задачи не поддерживаются).");
                } else if ("asyncBefore".equals(local) || "asyncAfter".equals(local)) {
                    if ("true".equals(value)) {
                        element.setAttributeNS(FLOWABLE_NS, "flowable:async", "true");
                        notes.add("camunda:" + local + " → flowable:async (приблизительно: проверьте асинхронность шага).");
                    }
                } else if (CAMUNDA_ATTRIBUTES.containsKey(local)) {
                    element.setAttributeNS(FLOWABLE_NS, "flowable:" + CAMUNDA_ATTRIBUTES.get(local), value);
                    notes.add("camunda:" + local + " → flowable:" + CAMUNDA_ATTRIBUTES.get(local) + ".");
                } else {
                    notes.add("Удалён атрибут camunda:" + local + " (не поддерживается платформой).");
                }
            }
        }
    }

    private static void declareFlowableNamespace(Element definitions) {
        if (!definitions.hasAttributeNS(XMLConstants.XMLNS_ATTRIBUTE_NS_URI, "flowable")) {
            definitions.setAttributeNS(XMLConstants.XMLNS_ATTRIBUTE_NS_URI, "xmlns:flowable", FLOWABLE_NS);
        }
        if (definitions.hasAttributeNS(XMLConstants.XMLNS_ATTRIBUTE_NS_URI, "camunda")) {
            definitions.removeAttributeNS(XMLConstants.XMLNS_ATTRIBUTE_NS_URI, "camunda");
        }
    }

    private static void renameToFlowable(Document doc, Element old) {
        Element replacement = doc.createElementNS(FLOWABLE_NS, "flowable:" + old.getLocalName());
        NamedNodeMap attributes = old.getAttributes();
        for (int i = 0; i < attributes.getLength(); i++) {
            Attr attr = (Attr) attributes.item(i);
            replacement.setAttributeNS(attr.getNamespaceURI(), attr.getName(), attr.getValue());
        }
        while (old.hasChildNodes()) replacement.appendChild(old.getFirstChild());
        old.getParentNode().replaceChild(replacement, old);
    }

    private static List<Element> allElements(Element root) {
        List<Element> result = new ArrayList<>();
        var list = root.getElementsByTagName("*");
        for (int i = 0; i < list.getLength(); i++) result.add((Element) list.item(i));
        return result;
    }

    private static List<Element> elementsIn(Element root, String ns, String localName) {
        List<Element> result = new ArrayList<>();
        var list = root.getElementsByTagNameNS(ns, localName);
        for (int i = 0; i < list.getLength(); i++) result.add((Element) list.item(i));
        return result;
    }

    private static List<Element> childElements(Element parent, String ns, String localName) {
        List<Element> result = new ArrayList<>();
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element child && ns.equals(child.getNamespaceURI()) && localName.equals(child.getLocalName())) {
                result.add(child);
            }
        }
        return result;
    }

    /** True when the node is still inside the document under {@code root} (it may have been removed earlier). */
    private static boolean isAttached(Node node, Element root) {
        for (Node current = node; current != null; current = current.getParentNode()) {
            if (current == root) return true;
        }
        return false;
    }

    private static String qualifiedName(Element element) {
        String prefix = element.getPrefix();
        return prefix == null ? element.getLocalName() : prefix + ":" + element.getLocalName();
    }

    private static String toJson(List<Map<String, Object>> fields) {
        try {
            return JSON.writeValueAsString(fields);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Form metadata cannot be serialized", exception);
        }
    }

    private static String serialize(Document doc) {
        try {
            Transformer transformer = TransformerFactory.newInstance().newTransformer();
            transformer.setOutputProperty(OutputKeys.ENCODING, StandardCharsets.UTF_8.name());
            transformer.setOutputProperty(OutputKeys.INDENT, "yes");
            transformer.setOutputProperty("{http://xml.apache.org/xslt}indent-amount", "2");
            StringWriter writer = new StringWriter();
            transformer.transform(new DOMSource(doc), new StreamResult(writer));
            return writer.toString();
        } catch (TransformerException exception) {
            throw new IllegalStateException("BPMN cannot be serialized", exception);
        }
    }

    /** Counts identical notes so that a file with 40 Bizagi attributes gives one line with ×40. */
    private static final class Notes {
        private final Map<String, Integer> counts = new LinkedHashMap<>();

        void add(String message) {
            counts.merge(message, 1, Integer::sum);
        }

        List<String> messages() {
            List<String> result = new ArrayList<>();
            counts.forEach((message, count) -> result.add(count > 1 ? message + " (×" + count + ")" : message));
            return result;
        }
    }
}
