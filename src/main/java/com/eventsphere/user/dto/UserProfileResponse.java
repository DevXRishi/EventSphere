package com.eventsphere.user.dto;

import java.time.Instant;
import java.util.Set;

public class UserProfileResponse {

    private Long userId;
    private String fullName;
    private String email;
    private String phone;
    private boolean emailVerified;
    private Instant createdAt;
    private Set<String> roles;

    public UserProfileResponse() {
    }

    public UserProfileResponse(Long userId, String fullName, String email, String phone, boolean emailVerified, Instant createdAt, Set<String> roles) {
        this.userId = userId;
        this.fullName = fullName;
        this.email = email;
        this.phone = phone;
        this.emailVerified = emailVerified;
        this.createdAt = createdAt;
        this.roles = roles;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public String getFullName() {
        return fullName;
    }

    public void setFullName(String fullName) {
        this.fullName = fullName;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getPhone() {
        return phone;
    }

    public void setPhone(String phone) {
        this.phone = phone;
    }

    public boolean isEmailVerified() {
        return emailVerified;
    }

    public void setEmailVerified(boolean emailVerified) {
        this.emailVerified = emailVerified;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(Instant createdAt) {
        this.createdAt = createdAt;
    }

    public Set<String> getRoles() {
        return roles;
    }

    public void setRoles(Set<String> roles) {
        this.roles = roles;
    }
}
