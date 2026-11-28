package com.telemetry.player.auth;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record RegisterRequest(
        @NotBlank @Size(min = 3, max = 50)
        @Pattern(regexp = "^[a-zA-Z0-9_.-]+$", message = "username may contain only letters, digits, _, ., -")
        String username,
        @NotBlank @Email @Size(max = 255)
        String email,
        @NotBlank @Size(min = 8, max = 72)
        String password,
        @NotBlank @Pattern(regexp = "^(APAC|EU|NA)$", message = "region must be APAC, EU, or NA")
        String region
) {
}
