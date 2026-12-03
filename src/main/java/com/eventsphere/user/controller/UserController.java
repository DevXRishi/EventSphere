package com.eventsphere.user.controller;

import com.eventsphere.auth.security.CustomUserDetails;
import com.eventsphere.user.dto.UserProfileResponse;
import com.eventsphere.user.service.UserService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/users")
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping("/me")
    public ResponseEntity<UserProfileResponse> getCurrentUser(Authentication authentication) {
        String email = authentication.getName();
        UserProfileResponse profile = userService.getProfileByEmail(email);
        return ResponseEntity.ok(profile);
    }

    @PostMapping("/become-organizer")
    public ResponseEntity<UserProfileResponse> becomeOrganizer(@AuthenticationPrincipal CustomUserDetails userDetails) {
        UserProfileResponse profile = userService.becomeOrganizer(userDetails.getUserId());
        return ResponseEntity.ok(profile);
    }
}
