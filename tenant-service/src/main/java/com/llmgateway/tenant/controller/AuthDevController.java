package com.llmgateway.tenant.controller;

import com.llmgateway.tenant.security.JwtTokenService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Local-dev convenience endpoint to mint HS256 JWTs for ADMIN / VIEWER testing without an external IdP.
 * Disabled in production via DEV_TOKEN_ENDPOINT_ENABLED=false.
 */
@RestController
@RequestMapping("/api/v1/auth")
@ConditionalOnProperty(name = "app.security.dev-token-endpoint.enabled", havingValue = "true")
public class AuthDevController {

    private final JwtTokenService jwtTokenService;

    public AuthDevController(JwtTokenService jwtTokenService) {
        this.jwtTokenService = jwtTokenService;
    }

    @PostMapping("/token")
    public TokenResponse issueToken(@Valid @RequestBody TokenRequest request) {
        String token = jwtTokenService.issueToken(request.username(), request.roles());
        return new TokenResponse(token, "Bearer");
    }

    public record TokenRequest(@NotBlank String username, @NotEmpty List<String> roles) {}
    public record TokenResponse(String accessToken, String tokenType) {}
}
