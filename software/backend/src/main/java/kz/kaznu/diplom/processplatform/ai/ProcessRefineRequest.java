package kz.kaznu.diplom.processplatform.ai;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

import java.util.List;

public record ProcessRefineRequest(
        @NotBlank @Size(max = 200_000) String bpmnXml,
        @NotBlank @Size(max = 4000) String instruction,
        @Size(max = 20) List<@NotNull @Valid Turn> history) {

    public record Turn(
            @NotNull @Pattern(regexp = "user|assistant") String role,
            @NotBlank @Size(max = 4000) String content) {
    }
}
