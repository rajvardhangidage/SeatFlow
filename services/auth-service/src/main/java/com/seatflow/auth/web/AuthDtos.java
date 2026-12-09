package com.seatflow.auth.web;

import com.seatflow.auth.user.User;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** Request and response bodies of the auth API. Entities are never returned directly. */
public final class AuthDtos {

    private AuthDtos() {
    }

    public record RegisterRequest(
            @NotBlank @Email @Size(max = 255) @Schema(example = "player1@example.com") String email,
            @NotBlank @Size(min = 8, max = 72) @Schema(example = "S3cretPass!") String password,
            @NotBlank @Size(max = 100) @Schema(example = "Player One") String displayName) {
    }

    public record LoginRequest(
            @NotBlank @Email @Schema(example = "player1@example.com") String email,
            @NotBlank @Schema(example = "S3cretPass!") String password) {
    }

    public record UserDto(Long id, String email, String displayName, String role) {
        public static UserDto from(User user) {
            return new UserDto(user.getId(), user.getEmail(), user.getDisplayName(), user.getRole().name());
        }
    }

    public record AuthResponse(String accessToken, String tokenType, long expiresIn, UserDto user) {
    }
}
