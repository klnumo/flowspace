package kz.kaznu.diplom.processplatform.ai;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BpmnToDslConverterTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private ProcessDslValidator validator;
    private ProcessDslToBpmnTransformer transformer;
    private BpmnToDslConverter converter;

    @BeforeEach
    void setUp() {
        validator = new ProcessDslValidator(objectMapper);
        transformer = new ProcessDslToBpmnTransformer();
        converter = new BpmnToDslConverter(objectMapper, validator);
    }

    @Test
    void roundTripPreservesRolesFormsGatewaysAndDeadlines() {
        JsonNode dsl = validator.validate("""
                {
                  "schemaVersion":"1.0",
                  "process":{"key":"leaveRequest","name":"Отпуск & согласование","description":"Заявка <на отпуск>","version":1},
                  "roles":[
                    {"id":"employee","name":"Сотрудник"},
                    {"id":"manager","name":"Руководитель (отдел)","candidateGroup":"managers"}
                  ],
                  "fields":[
                    {"id":"reason","label":"Причина \\"отпуска\\"","type":"string","required":true,"minLength":3,"maxLength":200},
                    {"id":"approved","label":"Одобрено","type":"boolean"},
                    {"id":"days","label":"Дней","type":"integer","minimum":1,"maximum":30,"enum":[7,14]}
                  ],
                  "elements":[
                    {"id":"start","type":"startEvent","name":"Начало"},
                    {"id":"fill","type":"userTask","name":"Заполнить","roleRef":"employee","formFieldRefs":["reason","days"]},
                    {"id":"review","type":"userTask","name":"Проверить","roleRef":"manager","formFieldRefs":["approved"],"dueIn":"P2D"},
                    {"id":"decision","type":"exclusiveGateway","name":"Решение","defaultFlowRef":"toRejected"},
                    {"id":"done","type":"endEvent","name":"Одобрено"},
                    {"id":"rejected","type":"endEvent","name":"Отклонено"}
                  ],
                  "flows":[
                    {"id":"f1","sourceRef":"start","targetRef":"fill"},
                    {"id":"f2","sourceRef":"fill","targetRef":"review"},
                    {"id":"f3","sourceRef":"review","targetRef":"decision"},
                    {"id":"toDone","sourceRef":"decision","targetRef":"done","conditionExpression":"${approved == true}"},
                    {"id":"toRejected","sourceRef":"decision","targetRef":"rejected"}
                  ]
                }
                """);

        var result = converter.convert(transformer.transform(dsl));

        assertThat((JsonNode) result.dsl()).isEqualTo(dsl);
        assertThat(result.warnings()).singleElement().asString().contains("Расположение элементов");
    }

    @Test
    void convertsManuallyDrawnTaskAndReportsAddedDefaults() {
        var result = converter.convert(diagram(
                "<bpmn:userTask id=\"task\" name=\"Согласовать\" flowable:candidateGroups=\"directors\" />"));

        assertThat(result.dsl().at("/roles/0/candidateGroup").asText()).isEqualTo("directors");
        assertThat(result.dsl().at("/elements/1/roleRef").asText())
                .isEqualTo(result.dsl().at("/roles/0/id").asText());
        assertThat(result.warnings()).anySatisfy(warning -> assertThat(warning).contains("не имела роли"));
    }

    @Test
    void splitsSharedRoleWhenAssignmentWasChangedInEditor() {
        var result = converter.convert(diagram("""
                <bpmn:userTask id="task" name="Первая" flowable:assignee="${initiator}">
                  <bpmn:documentation>Role: Менеджер (manager)</bpmn:documentation>
                </bpmn:userTask>
                <bpmn:userTask id="second" name="Вторая" flowable:candidateGroups="directors">
                  <bpmn:documentation>Role: Менеджер (manager)</bpmn:documentation>
                </bpmn:userTask>
                <bpmn:sequenceFlow id="f3" sourceRef="second" targetRef="end" />
                """, "second"));

        assertThat(result.dsl().path("roles")).hasSize(2);
        assertThat(result.warnings()).anySatisfy(warning -> assertThat(warning).contains("роль разделена"));
    }

    @Test
    void rejectsContentTheDslCannotExpress() {
        assertRejected("<bpmn:serviceTask id=\"task\" name=\"Отправить\" />", "сервисная задача");
        assertRejected("<bpmn:userTask id=\"task\" name=\"A\" flowable:assignee=\"admin\" />", "исполнитель");
        assertRejected("<bpmn:userTask id=\"task\" name=\"A\" flowable:candidateUsers=\"u1\" />", "candidateUsers");
        assertRejected("<bpmn:userTask id=\"task\" name=\"A\" flowable:candidateGroups=\"a,b\" />", "одна группа");
        assertRejected("<bpmn:userTask id=\"task\" name=\"A\" flowable:dueDate=\"2026-12-31\" />", "срок");
        assertRejected("<bpmn:userTask id=\"task\" name=\"A\" flowable:formKey=\"form\" />", "formKey");
        assertRejected("<bpmn:userTask id=\"task\" name=\"A\"><bpmn:multiInstanceLoopCharacteristics />"
                + "</bpmn:userTask>", "не переносится");
        assertRejected("<bpmn:userTask id=\"task\" name=\"A\" />"
                + "<bpmn:boundaryEvent id=\"timer\" attachedToRef=\"task\" />", "граничное событие");
    }

    @Test
    void rejectsDoctypeToPreventExternalEntities() {
        String xml = "<?xml version=\"1.0\"?><!DOCTYPE x [<!ENTITY secret SYSTEM \"file:///etc/passwd\">]>"
                + "<bpmn:definitions xmlns:bpmn=\"http://www.omg.org/spec/BPMN/20100524/MODEL\">&secret;"
                + "</bpmn:definitions>";

        assertThatThrownBy(() -> converter.convert(xml))
                .isInstanceOf(InvalidProcessDraftException.class)
                .hasMessageContaining("DOCTYPE");
    }

    private void assertRejected(String body, String messagePart) {
        assertThatThrownBy(() -> converter.convert(diagram(body)))
                .isInstanceOf(InvalidProcessDraftException.class)
                .hasMessageContaining(messagePart);
    }

    private static String diagram(String body) {
        return diagram(body, null);
    }

    /** start -> "task" [-> secondTask] -> end; the body declares the tasks and any extra flow. */
    private static String diagram(String body, String secondTask) {
        return """
                <bpmn:definitions xmlns:bpmn="http://www.omg.org/spec/BPMN/20100524/MODEL"
                    xmlns:flowable="http://flowable.org/bpmn" targetNamespace="test">
                  <bpmn:process id="manual" name="Ручной" isExecutable="true">
                    <bpmn:startEvent id="start" name="Начало" />
                    %s
                    <bpmn:endEvent id="end" name="Конец" />
                    <bpmn:sequenceFlow id="f1" sourceRef="start" targetRef="task" />
                    <bpmn:sequenceFlow id="f2" sourceRef="task" targetRef="%s" />
                  </bpmn:process>
                </bpmn:definitions>
                """.formatted(body, secondTask == null ? "end" : secondTask);
    }
}
