package kz.kaznu.diplom.processplatform.bpmnimport;

import java.util.List;

/**
 * Normalized BPMN 2.0 XML ready for the editor, plus human-readable notes about every change.
 * Warnings are informational: the diagram was preserved, but the user should review them before publishing.
 */
public record BpmnImportResponse(String bpmnXml, List<String> warnings) {
}
