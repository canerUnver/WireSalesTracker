package com.wiresales.auth;

import com.wiresales.auth.AuthDtos.AuthResponse;
import com.wiresales.auth.AuthDtos.LoginRequest;
import com.wiresales.auth.AuthDtos.TokenRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
@Tag(name = "Auth")
public class AuthController {

	private final AuthService auth;
	private final ClientIpResolver clientIp;

	public AuthController(AuthService auth, ClientIpResolver clientIp) {
		this.auth = auth;
		this.clientIp = clientIp;
	}

	@Operation(summary = "Log in with email and password")
	@PostMapping("/login")
	public AuthResponse login(@Valid @RequestBody LoginRequest request, HttpServletRequest http) {
		return auth.login(request, clientIp.resolve(http));
	}

	@Operation(summary = "Rotate the refresh token and get a new access token")
	@PostMapping("/refresh")
	public AuthResponse refresh(@Valid @RequestBody TokenRequest request, HttpServletRequest http) {
		return auth.refresh(request.refreshToken(), clientIp.resolve(http));
	}

	@Operation(summary = "Revoke the session of a refresh token (idempotent)")
	@PostMapping("/logout")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void logout(@Valid @RequestBody TokenRequest request) {
		auth.logout(request.refreshToken());
	}
}
