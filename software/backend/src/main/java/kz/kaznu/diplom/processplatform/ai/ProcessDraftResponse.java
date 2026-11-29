package kz.kaznu.diplom.processplatform.ai;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;

public record ProcessDraftResponse(JsonNode dsl, String bpmnXml, List<String> warnings) {
}
