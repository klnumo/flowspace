package kz.kaznu.diplom.processplatform.bpmnimport;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Normalizes a BPMN 2.0 file exported by Camunda or Bizagi into the Flowable dialect used by the platform.
 * Nothing is deployed here: the user reviews the result in the editor and publishes it explicitly.
 */
@RestController
@RequestMapping("/api/v1/bpmn-imports")
public class BpmnImportController {

    private final BpmnImportService importService;

    public BpmnImportController(BpmnImportService importService) {
        this.importService = importService;
    }

    @PostMapping(consumes = {MediaType.APPLICATION_XML_VALUE, MediaType.TEXT_XML_VALUE})
    public BpmnImportResponse importBpmn(@RequestBody String xml) {
        return importService.normalize(xml);
    }

    @ExceptionHandler(InvalidBpmnImportException.class)
    ProblemDetail handleInvalidImport(InvalidBpmnImportException exception) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.BAD_REQUEST, exception.getMessage());
    }
}
