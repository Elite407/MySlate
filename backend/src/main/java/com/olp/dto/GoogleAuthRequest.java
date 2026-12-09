package com.olp.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

public class GoogleAuthRequest {

    @Email(message = "Please provide a valid email address")
    private String email;

    private String name;

    @NotBlank(message = "Google credential is required")
    private String idToken;

    private String role;
    private String expertise;
    private String qualification;

    public GoogleAuthRequest() {}

    public GoogleAuthRequest(String email, String name, String idToken) {
        this.email = email;
        this.name = name;
        this.idToken = idToken;
    }

    public GoogleAuthRequest(String email, String name, String idToken, String role, String expertise, String qualification) {
        this.email = email;
        this.name = name;
        this.idToken = idToken;
        this.role = role;
        this.expertise = expertise;
        this.qualification = qualification;
    }

    public String getEmail() {
        return email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getIdToken() {
        return idToken;
    }

    public void setIdToken(String idToken) {
        this.idToken = idToken;
    }

    public String getRole() {
        return role;
    }

    public void setRole(String role) {
        this.role = role;
    }

    public String getExpertise() {
        return expertise;
    }

    public void setExpertise(String expertise) {
        this.expertise = expertise;
    }

    public String getQualification() {
        return qualification;
    }

    public void setQualification(String qualification) {
        this.qualification = qualification;
    }
}
