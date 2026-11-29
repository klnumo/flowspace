package kz.kaznu.diplom.processplatform.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record DeployProcessRequest(
        @NotBlank
        @Pattern(regexp = "^[A-Za-z][A-Za-z0-9._-]{1,99}$")
        String processKey,
        @NotBlank
        @Size(max = 200)
        String name,
        @NotBlank
        @Size(max = 1_000_000)
        String bpmnXml) {
}
