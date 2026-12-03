package com.wiresales.auth;

import com.wiresales.auth.AuthDtos.ChangePasswordRequest;
import com.wiresales.quote.BadgeService;
import com.wiresales.quote.QuoteDtos.Badges;
import com.wiresales.user.UserResponse;
import com.wiresales.user.UserService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/me")
@Tag(name = "Me")
public class MeController {

	private final UserService users;
	private final AuthService auth;
	private final BadgeService badges;

	public MeController(UserService users, AuthService auth, BadgeService badges) {
		this.users = users;
		this.auth = auth;
		this.badges = badges;
	}

	@Operation(summary = "The current user")
	@GetMapping
	public UserResponse me() {
		return users.me();
	}

	@Operation(summary = "Badge counts: dueFollowUps (own due/overdue follow-ups) and pendingApprovals (managers; null for a rep)")
	@GetMapping("/badges")
	public Badges badges() {
		return badges.badges();
	}

	@Operation(summary = "Change own password; revokes the other sessions")
	@PostMapping("/password")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void changePassword(@Valid @RequestBody ChangePasswordRequest request) {
		auth.changePassword(request.currentPassword(), request.newPassword(), request.refreshToken());
	}
}
