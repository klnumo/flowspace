package kz.kaznu.diplom.processplatform.bpmnimport;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BpmnImportServiceTest {

    private final BpmnImportService service = new BpmnImportService();

    private static final String CAMUNDA_PROCESS = """
            <?xml version="1.0" encoding="UTF-8"?>
            <bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
                              xmlns:bpmndi="http://www.omg.org/spec/BPMN/20100524/DI"
                              xmlns:dc="http://www.omg.org/spec/DD/20100524/DC"
                              xmlns:di="http://www.omg.org/spec/DD/20100524/DI"
                              xmlns:camunda="http://camunda.org/schema/1.0/bpmn"
                              id="Definitions_1" targetNamespace="http://bpmn.io/schema/bpmn">
              <bpmn:process id="leave" isExecutable="true">
                <bpmn:startEvent id="start">
                  <bpmn:extensionElements>
                    <camunda:formData>
                      <camunda:formField id="days" label="Дней" type="long">
                        <camunda:validation><camunda:constraint name="required" /></camunda:validation>
                      </camunda:formField>
                    </camunda:formData>
                  </bpmn:extensionElements>
                </bpmn:startEvent>
                <bpmn:userTask id="review" name="Проверить" camunda:assignee="demo" camunda:candidateGroups="managers" camunda:dueDate="P2D">
                  <bpmn:extensionElements>
                    <camunda:inputOutput><camunda:inputParameter name="x">1</camunda:inputParameter></camunda:inputOutput>
                    <camunda:taskListener event="create" class="com.example.Listener" />
                  </bpmn:extensionElements>
                </bpmn:userTask>
                <bpmn:serviceTask id="ext" name="Внешняя" camunda:type="external" camunda:topic="payments" />
                <bpmn:endEvent id="end" />
                <bpmn:sequenceFlow id="f1" sourceRef="start" targetRef="review" />
                <bpmn:sequenceFlow id="f2" sourceRef="review" targetRef="ext" />
                <bpmn:sequenceFlow id="f3" sourceRef="ext" targetRef="end" />
              </bpmn:process>
              <bpmndi:BPMNDiagram id="D1">
                <bpmndi:BPMNPlane id="P1" bpmnElement="leave">
                  <bpmndi:BPMNShape id="review_di" bpmnElement="review">
                    <dc:Bounds x="200" y="100" width="100" height="80" />
                  </bpmndi:BPMNShape>
                </bpmndi:BPMNPlane>
              </bpmndi:BPMNDiagram>
            </bpmn:definitions>
            """;

    private static final String BIZAGI_PROCESS = """
            <?xml version="1.0" encoding="UTF-8"?>
            <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"
                         xmlns:bizagi="http://www.bizagi.com/bpmn/extension"
                         xmlns:bpmndi="http://www.omg.org/spec/BPMN/20100524/DI"
                         xmlns:dc="http://www.omg.org/spec/DD/20100524/DC"
                         xmlns:di="http://www.omg.org/spec/DD/20100524/DI"
                         id="Defs" targetNamespace="urn:bizagi">
              <process id="order" name="Заказ" isExecutable="true">
                <startEvent id="s1">
                  <extensionElements><bizagi:metadata guid="abc"><bizagi:step>1</bizagi:step></bizagi:metadata></extensionElements>
                </startEvent>
                <userTask id="t1" name="Утвердить" bizagi:role="boss">
                  <extensionElements><bizagi:form>x</bizagi:form></extensionElements>
                </userTask>
                <endEvent id="e1" />
                <sequenceFlow id="sf1" sourceRef="s1" targetRef="t1" />
                <sequenceFlow id="sf2" sourceRef="t1" targetRef="e1" />
              </process>
              <bpmndi:BPMNDiagram id="D">
                <bpmndi:BPMNPlane id="P" bpmnElement="order">
                  <bpmndi:BPMNShape id="t1_di" bpmnElement="t1"><dc:Bounds x="10" y="10" width="100" height="80" /></bpmndi:BPMNShape>
                </bpmndi:BPMNPlane>
              </bpmndi:BPMNDiagram>
            </definitions>
            """;

    @Test
    void convertsCamundaAttributesFormDataAndDropsUnsupportedParts() {
        BpmnImportResponse response = service.normalize(CAMUNDA_PROCESS);
        String xml = response.bpmnXml();

        assertThat(xml).contains("flowable:assignee=\"demo\"", "flowable:candidateGroups=\"managers\"", "flowable:dueDate=\"P2D\"");
        assertThat(xml).contains("xmlns:flowable=\"http://flowable.org/bpmn\"");
        assertThat(xml).doesNotContain("camunda:", "camunda.org");
        assertThat(xml).contains("FLOWSPACE_FORM_SCHEMA_V1:");
        assertThat(xml).contains("\"id\":\"days\"", "\"type\":\"integer\"", "\"required\":true");
        assertThat(xml).contains("<bpmndi:BPMNDiagram", "x=\"200\"", "y=\"100\"");
        assertThat(xml).contains("flowable:taskListener", "event=\"create\"");
        assertThat(xml).doesNotContain("inputOutput");
        assertThat(response.warnings()).anyMatch(w -> w.startsWith("Внешние задачи Camunda"));
        assertThat(response.warnings()).anyMatch(w -> w.contains("camunda:inputOutput"));
        assertThat(response.warnings()).anyMatch(w -> w.contains("Поля формы camunda:formData перенесены"));
    }

    @Test
    void removesBizagiExtensionsAndKeepsProcessAndDiagram() {
        BpmnImportResponse response = service.normalize(BIZAGI_PROCESS);
        String xml = response.bpmnXml();

        assertThat(xml).doesNotContain("bizagi:");
        assertThat(xml).contains("<process id=\"order\"", "BPMNDiagram", "sequenceFlow id=\"sf1\"");
        assertThat(response.warnings()).anyMatch(w -> w.contains("Удалён элемент расширения «bizagi:metadata»"));
        assertThat(response.warnings()).anyMatch(w -> w.contains("Удалён атрибут «bizagi:role»"));
    }

    @Test
    void rejectsInvalidXml() {
        assertThatThrownBy(() -> service.normalize("<definitions><process>"))
                .isInstanceOf(InvalidBpmnImportException.class)
                .hasMessageContaining("не является корректным XML");
    }

    @Test
    void rejectsDoctypeToBlockExternalEntities() {
        String xxe = "<?xml version=\"1.0\"?><!DOCTYPE d [<!ENTITY e SYSTEM \"file:///etc/passwd\">]>"
                + "<definitions xmlns=\"http://www.omg.org/spec/BPMN/20100524/MODEL\">&e;</definitions>";
        assertThatThrownBy(() -> service.normalize(xxe))
                .isInstanceOf(InvalidBpmnImportException.class)
                .hasMessageContaining("DOCTYPE");
    }

    @Test
    void rejectsNonBpmnRoot() {
        assertThatThrownBy(() -> service.normalize("<project xmlns=\"http://maven.apache.org/POM/4.0.0\" />"))
                .isInstanceOf(InvalidBpmnImportException.class)
                .hasMessageContaining("Файл не похож на BPMN 2.0");
    }

    @Test
    void rejectsFileWithoutProcess() {
        String noProcess = "<definitions xmlns=\"http://www.omg.org/spec/BPMN/20100524/MODEL\" />";
        assertThatThrownBy(() -> service.normalize(noProcess))
                .isInstanceOf(InvalidBpmnImportException.class)
                .hasMessageContaining("нет процесса");
    }

    @Test
    void rejectsEmptyFile() {
        assertThatThrownBy(() -> service.normalize("   "))
                .isInstanceOf(InvalidBpmnImportException.class)
                .hasMessageContaining("пуст");
    }
}
